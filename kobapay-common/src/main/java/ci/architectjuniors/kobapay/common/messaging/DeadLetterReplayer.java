package ci.architectjuniors.kobapay.common.messaging;

import java.io.IOException;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import org.springframework.amqp.AmqpIOException;
import org.springframework.amqp.rabbit.connection.Connection;
import org.springframework.amqp.rabbit.connection.ConnectionFactory;
import org.springframework.amqp.rabbit.connection.RabbitUtils;
import org.springframework.security.authentication.AuthenticationServiceException;
import org.springframework.security.core.AuthenticationException;

import com.rabbitmq.client.AMQP;
import com.rabbitmq.client.Channel;
import com.rabbitmq.client.GetResponse;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

/**
 * Moves the messages of a dead letter queue back to their main queue once the main queue has been drained.
 *
 * <p>Scenario: a RabbitMQ policy limits the main queue to N messages. When M &gt; N messages arrive, N stay in the
 * main queue and M - N are dead-lettered ({@code maxlen}). When the consumer has processed the N messages (the main
 * queue is empty), up to N messages of the dead letter queue are published to the main queue again, and so on until
 * the dead letter queue is empty.
 *
 * <p>Only the messages that never reached a consumer's verdict are replayed ({@code maxlen}, {@code expired}). A
 * message {@code rejected} by the consumer (bad token, missing scope, malformed payload) would fail again, so it is
 * left in the dead letter queue for a human to look at. The same goes for a message whose token was not issued to this
 * service. Such a message does not block the ones behind it.
 *
 * <p>The token of a message that waited in the dead letter queue is checked and, when expired, replaced by a fresh
 * one (see {@link OwnTokenRefresher}).
 *
 * <p>Each message is moved in one RabbitMQ transaction (get, publish, ack): it is never lost, and never duplicated by
 * this job. When Keycloak or the broker is unavailable the message stays where it is and the run stops.
 */
@Slf4j
@RequiredArgsConstructor
public class DeadLetterReplayer {

    static final String AUTHORIZATION_HEADER = BearerTokenPostProcessor.AUTHORIZATION_HEADER;
    private static final String DEATH_HEADER = "x-death";
    private static final String LAST_DEATH_REASON_HEADER = "x-last-death-reason";
    private static final Set<String> REPLAYABLE_REASONS = Set.of("maxlen", "expired");

    private final ConnectionFactory connectionFactory;
    private final OwnTokenRefresher tokenRefresher;
    private final DeadLetterRetryProperties properties;

    private enum Outcome { REPLAYED, SKIPPED, EMPTY, UNAVAILABLE }

    /**
     * One run for one route: when the main queue is empty, moves up to {@code queueCapacity} messages back to it.
     *
     * @return the number of messages replayed
     */
    public int replay(DeadLetterRoute route) {
        Connection connection = connectionFactory.createConnection();
        try {
            if (readyMessages(connection, route.mainQueue()) > 0) {
                return 0;
            }
            return moveBatch(connection, route);
        } finally {
            RabbitUtils.closeConnection(connection);
        }
    }

    private int moveBatch(Connection connection, DeadLetterRoute route) {
        Channel channel = connection.createChannel(true);
        try {
            int replayed = 0;
            // A skipped message stays unacknowledged until the channel is closed, then RabbitMQ puts it back in the
            // dead letter queue at its place: the loop can therefore go past it.
            while (replayed < properties.queueCapacity()) {
                Outcome outcome = moveNext(channel, route);
                if (outcome == Outcome.EMPTY || outcome == Outcome.UNAVAILABLE) {
                    break;
                }
                if (outcome == Outcome.REPLAYED) {
                    replayed++;
                }
            }
            if (replayed > 0) {
                log.info("{} message(s) replayed from {} to {}", replayed, route.deadLetterQueue(),
                        route.mainQueue());
            }
            return replayed;
        } catch (IOException e) {
            throw new AmqpIOException(e);
        } finally {
            RabbitUtils.closeChannel(channel);
        }
    }

    /** Messages waiting in the queue: the ones a {@code max-length} policy counts (not the ones being processed). */
    private int readyMessages(Connection connection, String queue) {
        Channel channel = connection.createChannel(false);
        try {
            return (int) channel.messageCount(queue);
        } catch (IOException e) {
            throw new AmqpIOException(e);
        } finally {
            RabbitUtils.closeChannel(channel);
        }
    }

    private Outcome moveNext(Channel channel, DeadLetterRoute route) throws IOException {
        GetResponse response = channel.basicGet(route.deadLetterQueue(), false);
        if (response == null) {
            return Outcome.EMPTY;
        }
        AMQP.BasicProperties messageProperties = response.getProps();
        Map<String, Object> headers = messageProperties.getHeaders() == null
                ? new HashMap<>() : new HashMap<>(messageProperties.getHeaders());

        String skipReason = notReplayableReason(headers);
        if (skipReason != null) {
            log.warn("Message of {} left in place: {}", route.deadLetterQueue(), skipReason);
            return Outcome.SKIPPED;
        }

        Optional<byte[]> freshAuthorization;
        try {
            freshAuthorization = tokenRefresher.refreshIfExpired(headers.get(AUTHORIZATION_HEADER));
        } catch (AuthenticationServiceException | IllegalStateException unavailable) {
            // Keycloak unreachable: not the message's fault. It stays in the queue until the next run.
            log.warn("Retry of {} postponed: {}", route.deadLetterQueue(), unavailable.getMessage());
            return Outcome.UNAVAILABLE;
        } catch (AuthenticationException invalid) {
            log.warn("Message of {} left in place: token not issued to this service ({})",
                    route.deadLetterQueue(), invalid.getMessage());
            return Outcome.SKIPPED;
        }

        headers.remove(DEATH_HEADER);
        freshAuthorization.ifPresent(authorization -> headers.put(AUTHORIZATION_HEADER, authorization));
        channel.basicPublish(route.exchange(), route.routingKey(), messageProperties.builder().headers(headers).build(),
                response.getBody());
        channel.basicAck(response.getEnvelope().getDeliveryTag(), false);
        channel.txCommit();
        return Outcome.REPLAYED;
    }

    /** Why the message must not be replayed, or {@code null} when it may be. */
    private static String notReplayableReason(Map<String, Object> headers) {
        String deathReason = deathReason(headers);
        if (deathReason == null) {
            return "unknown death reason";
        }
        if (!REPLAYABLE_REASONS.contains(deathReason)) {
            return "dead-lettered with reason '" + deathReason + "'";
        }
        return null;
    }

    /** Most recent reason RabbitMQ recorded for dead-lettering the message ({@code x-death} lists it first). */
    private static String deathReason(Map<String, Object> headers) {
        if (headers.get(DEATH_HEADER) instanceof List<?> deaths && !deaths.isEmpty()
                && deaths.get(0) instanceof Map<?, ?> latest && latest.get("reason") != null) {
            return latest.get("reason").toString();
        }
        Object last = headers.get(LAST_DEATH_REASON_HEADER);
        return last == null ? null : last.toString();
    }
}
