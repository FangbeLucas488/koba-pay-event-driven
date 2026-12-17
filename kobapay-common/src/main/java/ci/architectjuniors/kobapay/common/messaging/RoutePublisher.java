package ci.architectjuniors.kobapay.common.messaging;

import java.util.function.Consumer;

import org.springframework.amqp.AmqpException;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessagePostProcessor;
import org.springframework.amqp.rabbit.core.RabbitOperations;
import org.springframework.amqp.rabbit.core.RabbitTemplate;

import ci.architectjuniors.kobapay.common.exception.MessagingUnavailableException;
import lombok.RequiredArgsConstructor;

/**
 * Publishes the messages of ONE route to its main queue and makes sure RabbitMQ really accepted them.
 *
 * <p>Its only job is the main queue. What happens to a message the queue cannot keep (rejected by the consumer, queue
 * limit reached) is decided by RabbitMQ, which dead-letters it (see {@link MessagingTopology}); the sender never
 * publishes to a dead letter queue.
 *
 * <p>Why "confirmed": the broker can refuse a message without any exception on the sender side. Only a publisher
 * confirm tells the sender about it, so every publication waits for the broker answer. This needs
 * {@code spring.rabbitmq.publisher-confirm-type=correlated}.
 */
@RequiredArgsConstructor
public class RoutePublisher {

    private static final long CONFIRM_TIMEOUT_MILLIS = 5_000;

    private final RabbitTemplate rabbitTemplate;
    private final DeadLetterRoute route;

    /**
     * Sends a business object to the main queue. The user logged in on the calling thread (read from the
     * {@code SecurityContextHolder}) is added to the {@code X-User-Id} header automatically: callers pass nothing.
     *
     * @param postProcessor adds the other headers (e.g. the inter-service tokens)
     * @throws MessagingUnavailableException if the broker cannot be reached or did not confirm the message
     */
    public void publish(Object payload, MessagePostProcessor postProcessor) {
        try {
            sendAndWaitForConfirm(operations -> operations.convertAndSend(
                    route.exchange(), route.routingKey(), payload,
                    UserIdentityPostProcessor.currentUserAnd(postProcessor)));
        } catch (AmqpException refused) {
            throw new MessagingUnavailableException("Message could not be published to " + route.mainQueue(), refused);
        }
    }

    /**
     * Sends an already built message (read from the dead letter queue) to the main queue.
     *
     * @throws AmqpException if the broker did not confirm the message, so the caller must keep its copy
     */
    public void republish(Message message) {
        sendAndWaitForConfirm(operations -> operations.send(route.exchange(), route.routingKey(), message));
    }

    /** Runs the publication and the wait for the broker answer on the SAME channel. */
    private void sendAndWaitForConfirm(Consumer<RabbitOperations> sendAction) {
        rabbitTemplate.invoke(operations -> {
            sendAction.accept(operations);
            operations.waitForConfirmsOrDie(CONFIRM_TIMEOUT_MILLIS);
            return null;
        });
    }
}
