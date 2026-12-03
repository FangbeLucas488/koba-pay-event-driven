package ci.architectjuniors.kobapay.common.messaging;

import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

import org.springframework.amqp.AmqpException;
import org.aopalliance.aop.Advice;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageListener;
import org.springframework.amqp.rabbit.connection.AbstractConnectionFactory;
import org.springframework.amqp.rabbit.connection.CachingConnectionFactory;
import org.springframework.amqp.rabbit.connection.ConnectionFactory;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.amqp.rabbit.transaction.RabbitTransactionManager;
import org.springframework.aop.framework.ProxyFactory;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.transaction.support.TransactionTemplate;

import lombok.extern.slf4j.Slf4j;

/**
 * Moves the messages RabbitMQ parked in the dead letter queue (DLQ) back to the main queue. That is all it does: it
 * neither reads nor checks the tokens of the messages.
 *
 * <p>One {@link #replayDeadLetters() run} (started by {@link DeadLetterRetryScheduler}):
 * <ol>
 *   <li>takes a snapshot of the DLQ depth, then processes at most that many messages, each one inside its own
 *       RabbitMQ transaction;</li>
 *   <li>sends the message to the main queue, up to {@code max-attempts} times (5 by default). It does NOT look at
 *       how full the main queue is: it just tries;</li>
 *   <li>if all the attempts fail, the message goes back to the DLQ. Messages added to the DLQ during this run wait
 *       for the next run.</li>
 * </ol>
 *
 * <p>The {@code messageAdvice} given to the constructor wraps step 2 (the move of ONE message). It is where the
 * caller plugs the token handling ({@link BearerTokenPreProcessor#renewing}); this class does not know what it does.
 * An advice can skip a message (it is then removed from the DLQ without being sent) or throw (the transaction rolls
 * back and the message stays in the DLQ).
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
    private final RoutePublisher routePublisher;
    private final DeadLetterRetryProperties properties;
    /** Reads the DLQ; "channelTransacted" means the read is acknowledged only when the transaction commits. */
    private final RabbitTemplate transactedReceiveTemplate;
    private final TransactionTemplate transactionTemplate;
    /** Moves ONE message to the main queue, wrapped in the advice given to the constructor. */
    private final MessageListener messageMover;
    /** Factory dedicated to the transactional read of the DLQ (publisher confirms off). */
    private final CachingConnectionFactory receiveConnectionFactory;

    /**
     * @param messageAdvice advice wrapped around the move of each message (e.g. a {@link BearerTokenPreProcessor})
     */
    // Written by hand (no Lombok): three fields are built from the ConnectionFactory.
    public DeadLetterReplayer(DeadLetterRoute route, RoutePublisher routePublisher, DeadLetterRetryProperties properties,
                              ConnectionFactory connectionFactory, Advice messageAdvice) {
        this.route = route;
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
        this.messageMover = adviseMover(this::publishWithAttempts, messageAdvice);
    }

    private static MessageListener adviseMover(MessageListener mover, Advice advice) {
        ProxyFactory proxyFactory = new ProxyFactory();
        proxyFactory.setInterfaces(MessageListener.class);
        proxyFactory.setTarget(mover);
        proxyFactory.addAdvice(advice);
        return (MessageListener) proxyFactory.getProxy();
    }

    @Override
    public void destroy() {
        receiveConnectionFactory.destroy();
    }

    /** One run of the job. Never throws: whatever goes wrong, the messages stay in the DLQ for the next run. */
    public void replayDeadLetters() {
        int handledCount = 0;
        try {
            int messagesAtStart = transactedReceiveTemplate.execute(
                    channel -> channel.queueDeclarePassive(route.deadLetterQueue()).getMessageCount());
            handledCount = replaySnapshot(messagesAtStart,
                    () -> Boolean.TRUE.equals(transactionTemplate.execute(status -> replayOneMessage())));
        } catch (RuntimeException ex) {
            // The failed message is back in the DLQ (rollback): the next run will try again.
            log.warn("Replay from {} stopped, will retry on next run: {}", route.deadLetterQueue(), ex.toString());
        }
        if (handledCount > 0) {
            log.info("Handled {} message(s) from {} for {}", handledCount, route.deadLetterQueue(), route.mainQueue());
        }
    }

    static int replaySnapshot(int messagesAtStart, BooleanSupplier replayOneMessage) {
        int handledCount = 0;
        for (int message = 0; message < messagesAtStart; message++) {
            if (!replayOneMessage.getAsBoolean()) {
                break;
            }
            handledCount++;
        }
        return handledCount;
    }

    /**
     * Takes the first message of the DLQ and hands it to the mover (runs inside a transaction).
     *
     * @return false if the DLQ is empty, true if a message was taken (moved, or skipped by the advice)
     * @throws RuntimeException if the move failed (every attempt refused, or the advice threw): rolls the
     *                          transaction back, the message stays in the DLQ
     */
    private boolean replayOneMessage() {
        Message message = transactedReceiveTemplate.receive(route.deadLetterQueue());
        if (message == null) {
            return false;
        }
        messageMover.onMessage(message);
        return true;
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
