package ci.architectjuniors.kobapay.common.messaging;

import java.util.Optional;
import java.util.concurrent.TimeUnit;

import org.springframework.amqp.AmqpException;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.rabbit.connection.AbstractConnectionFactory;
import org.springframework.amqp.rabbit.connection.CachingConnectionFactory;
import org.springframework.amqp.rabbit.connection.ConnectionFactory;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.amqp.rabbit.transaction.RabbitTransactionManager;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.security.authentication.AuthenticationServiceException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.transaction.support.TransactionTemplate;

import ci.architectjuniors.kobapay.common.security.ServiceTokens;
import lombok.extern.slf4j.Slf4j;

/**
 * Moves the messages parked in the dead letter queue (DLQ) back to the main queue.
 *
 * <p>One {@link #replayDeadLetters() run} (started by {@link DeadLetterRetryScheduler}):
 * <ol>
 *   <li>takes the messages of the DLQ one by one, each one inside its own RabbitMQ transaction;</li>
 *   <li>if the access token of the message waited longer than the queue grace period, replaces its tokens (see
 *       {@link OwnTokenRefresher});</li>
 *   <li>sends the message to the main queue, up to {@code max-attempts} times (5 by default). It does NOT look at
 *       how full the main queue is: it just tries;</li>
 *   <li>if all the attempts fail, the message goes back to the DLQ and the run ends. The next run starts again with
 *       a new series of attempts, and so on until the DLQ is empty.</li>
 * </ol>
 *
 * <p>Why no message is ever lost: the message is read from the DLQ inside a transaction, so it is only removed from
 * the DLQ when the transaction commits. The commit happens AFTER the broker confirmed the republication. If anything
 * fails, the transaction rolls back and the message goes back to the DLQ. In the worst case (crash between the
 * confirm and the commit) the message is delivered twice, which is harmless because the consumers are idempotent
 * (they check the transaction reference).
 *
 * <p>Why a connection factory of its own: the application factory has publisher confirms turned on (needed by
 * {@link RoutePublisher}), and Spring AMQP then calls {@code confirmSelect} on EVERY channel it creates, transactional
 * ones included. RabbitMQ refuses it (\"cannot switch from tx to confirm mode\"). The DLQ is therefore read through a
 * second factory, on the same broker, with confirms off. The republication keeps using the confirmed channels of
 * {@link RoutePublisher}.
 *
 * <p>Not handled on purpose (for now): replay loops, and a "parking lot" for messages that never succeed.
 */
@Slf4j
public class DeadLetterReplayer implements DisposableBean {

    private final DeadLetterRoute route;
    private final OwnTokenRefresher tokenRefresher;
    private final RoutePublisher routePublisher;
    private final DeadLetterRetryProperties properties;
    /** Reads the DLQ; "channelTransacted" means the read is acknowledged only when the transaction commits. */
    private final RabbitTemplate transactedReceiveTemplate;
    private final TransactionTemplate transactionTemplate;
    /** Factory dedicated to the transactional read of the DLQ (publisher confirms off). */
    private final CachingConnectionFactory receiveConnectionFactory;

    // Written by hand (no Lombok): three fields are built from the ConnectionFactory.
    public DeadLetterReplayer(DeadLetterRoute route, OwnTokenRefresher tokenRefresher, RoutePublisher routePublisher,
                              DeadLetterRetryProperties properties, ConnectionFactory connectionFactory) {
        this.route = route;
        this.tokenRefresher = tokenRefresher;
        this.routePublisher = routePublisher;
        this.properties = properties;
        // Same broker and credentials (shared RabbitMQ client factory), but no publisher confirms.
        // Not a Spring bean on purpose: a second ConnectionFactory bean would disable the Boot auto-configuration.
        this.receiveConnectionFactory = new CachingConnectionFactory(
                ((AbstractConnectionFactory) connectionFactory).getRabbitConnectionFactory());
        this.transactedReceiveTemplate = new RabbitTemplate(receiveConnectionFactory);
        this.transactedReceiveTemplate.setChannelTransacted(true);
        // Not a Spring bean on purpose: a second transaction manager bean would disable the JPA one.
        this.transactionTemplate = new TransactionTemplate(new RabbitTransactionManager(receiveConnectionFactory));
    }

    @Override
    public void destroy() {
        receiveConnectionFactory.destroy();
    }

    /** One run of the job. Never throws: whatever goes wrong, the messages stay in the DLQ for the next run. */
    public void replayDeadLetters() {
        int replayedCount = 0;
        try {
            while (Boolean.TRUE.equals(transactionTemplate.execute(status -> replayOneMessage()))) {
                replayedCount++;
            }
        } catch (RuntimeException ex) {
            // The failed message is back in the DLQ (rollback): the next run will try again.
            log.warn("Replay from {} stopped, will retry on next run: {}", route.deadLetterQueue(), ex.toString());
        }
        if (replayedCount > 0) {
            log.info("Replayed {} message(s) from {} to {}", replayedCount, route.deadLetterQueue(), route.mainQueue());
        }
    }

    /**
     * Takes the first message of the DLQ and sends it back to the main queue (runs inside a transaction).
     *
     * @return false if the DLQ is empty, true if a message was taken (replayed, or dropped because its token is forged)
     * @throws AmqpException                  if every attempt was refused: rolls the transaction back
     * @throws AuthenticationServiceException if Keycloak is unreachable: rolls the transaction back
     */
    private boolean replayOneMessage() {
        Message message = transactedReceiveTemplate.receive(route.deadLetterQueue());
        if (message == null) {
            return false;
        }
        try {
            replaceTokensIfTooOld(message);
        } catch (AuthenticationServiceException keycloakUnavailable) {
            throw keycloakUnavailable;
        } catch (AuthenticationException forgedOrMissingToken) {
            // Committing the transaction removes the message from the DLQ for good.
            log.error("Dropping a message of {}: its token is invalid ({})",
                    route.deadLetterQueue(), forgedOrMissingToken.getMessage());
            return true;
        }
        publishWithAttempts(message);
        return true;
    }

    private void replaceTokensIfTooOld(Message message) {
        Object authorization = message.getMessageProperties().getHeader(BearerTokenPostProcessor.AUTHORIZATION_HEADER);
        Object refreshToken = message.getMessageProperties().getHeader(BearerTokenPostProcessor.REFRESH_TOKEN_HEADER);
        Optional<ServiceTokens> newTokens = tokenRefresher.refreshIfExpired(authorization, refreshToken);
        newTokens.ifPresent(tokens -> {
            new BearerTokenPostProcessor(tokens).postProcessMessage(message);
            log.info("Tokens of a message of {} replaced before the replay", route.deadLetterQueue());
        });
    }

    private void publishWithAttempts(Message message) {
        AmqpException lastRefusal = null;
        for (int attempt = 1; attempt <= properties.maxAttempts(); attempt++) {
            try {
                routePublisher.republish(message);
                return;
            } catch (AmqpException refused) {
                lastRefusal = refused;
                log.warn("Replay attempt {}/{} to {} was refused: {}",
                        attempt, properties.maxAttempts(), route.mainQueue(), refused.getMessage());
                if (attempt < properties.maxAttempts() && !pauseBeforeNextAttempt()) {
                    break;
                }
            }
        }
        // Rolls the transaction back: the message returns to the DLQ and waits for the next run.
        throw new AmqpException("All " + properties.maxAttempts() + " replay attempts to " + route.mainQueue()
                + " failed; the message stays in " + route.deadLetterQueue(), lastRefusal);
    }

    /** @return false if the thread was interrupted and the remaining attempts must be abandoned */
    private boolean pauseBeforeNextAttempt() {
        try {
            TimeUnit.MILLISECONDS.sleep(properties.attemptPause().toMillis());
            return true;
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            return false;
        }
    }
}
