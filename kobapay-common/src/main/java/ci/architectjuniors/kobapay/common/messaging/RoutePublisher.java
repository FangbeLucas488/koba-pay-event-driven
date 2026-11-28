package ci.architectjuniors.kobapay.common.messaging;

import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

import org.springframework.amqp.AmqpConnectException;
import org.springframework.amqp.AmqpException;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessagePostProcessor;
import org.springframework.amqp.rabbit.core.RabbitOperations;
import org.springframework.amqp.rabbit.core.RabbitTemplate;

import ci.architectjuniors.kobapay.common.exception.MessagingUnavailableException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

/**
 * Publishes the messages of ONE route and makes sure RabbitMQ really accepted them.
 *
 * <p>Why "confirmed": when a queue is full (RabbitMQ policy {@code overflow=reject-publish}) the broker silently
 * refuses the message. Only a publisher confirm tells the sender about it, so every publication below waits for the
 * broker answer. This needs {@code spring.rabbitmq.publisher-confirm-type=correlated}.
 *
 * <p>Flow of {@link #publish}: up to {@value #MAX_PUBLISH_ATTEMPTS} attempts on the main queue; if all are refused,
 * the message is parked in the dead letter queue (published directly, through the default exchange).
 * {@link DeadLetterReplayer} moves it back later with {@link #republish}.
 */
@Slf4j
@RequiredArgsConstructor
public class RoutePublisher {

    static final int MAX_PUBLISH_ATTEMPTS = 5;
    private static final long PAUSE_BETWEEN_ATTEMPTS_MILLIS = 200;
    private static final long CONFIRM_TIMEOUT_MILLIS = 5_000;
    private static final String DEFAULT_EXCHANGE = "";

    private final RabbitTemplate rabbitTemplate;
    private final DeadLetterRoute route;

    /**
     * Sends a business object to the main queue, or parks it in the dead letter queue if the main queue stays full.
     *
     * @throws MessagingUnavailableException if the broker cannot be reached or even the dead letter queue refuses it
     */
    public void publish(Object payload, MessagePostProcessor postProcessor) {
        for (int attempt = 1; attempt <= MAX_PUBLISH_ATTEMPTS; attempt++) {
            try {
                sendAndWaitForConfirm(operations -> operations.convertAndSend(
                        route.exchange(), route.routingKey(), payload, postProcessor));
                return;
            } catch (AmqpConnectException brokerDown) {
                // No need to retry: the dead letter queue lives on the same broker.
                throw new MessagingUnavailableException("RabbitMQ is unreachable", brokerDown);
            } catch (AmqpException refused) {
                log.warn("Publish attempt {}/{} to {} was refused: {}",
                        attempt, MAX_PUBLISH_ATTEMPTS, route.mainQueue(), refused.getMessage());
                if (attempt < MAX_PUBLISH_ATTEMPTS && !pauseBeforeNextAttempt()) {
                    break;
                }
            }
        }
        parkInDeadLetterQueue(payload, postProcessor);
    }

    /**
     * Sends an already built message (read from the dead letter queue) to the main queue.
     *
     * @throws AmqpException if the broker did not confirm the message, so the caller must keep its copy
     */
    public void republish(Message message) {
        sendAndWaitForConfirm(operations -> operations.send(route.exchange(), route.routingKey(), message));
    }

    private void parkInDeadLetterQueue(Object payload, MessagePostProcessor postProcessor) {
        try {
            sendAndWaitForConfirm(operations -> operations.convertAndSend(
                    DEFAULT_EXCHANGE, route.deadLetterQueue(), payload, postProcessor));
            log.warn("{} stayed full: message parked in {}", route.mainQueue(), route.deadLetterQueue());
        } catch (AmqpException notParked) {
            throw new MessagingUnavailableException(
                    "Message could neither be published to " + route.mainQueue()
                            + " nor parked in " + route.deadLetterQueue(), notParked);
        }
    }

    /** Runs the publication and the wait for the broker answer on the SAME channel. */
    private void sendAndWaitForConfirm(Consumer<RabbitOperations> sendAction) {
        rabbitTemplate.invoke(operations -> {
            sendAction.accept(operations);
            operations.waitForConfirmsOrDie(CONFIRM_TIMEOUT_MILLIS);
            return null;
        });
    }

    /** @return false if the thread was interrupted and the remaining attempts must be abandoned */
    private boolean pauseBeforeNextAttempt() {
        try {
            TimeUnit.MILLISECONDS.sleep(PAUSE_BETWEEN_ATTEMPTS_MILLIS);
            return true;
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            return false;
        }
    }
}
