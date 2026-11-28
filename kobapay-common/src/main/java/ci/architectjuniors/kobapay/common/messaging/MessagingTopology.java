package ci.architectjuniors.kobapay.common.messaging;

import org.springframework.amqp.core.Binding;
import org.springframework.amqp.core.BindingBuilder;
import org.springframework.amqp.core.Declarables;
import org.springframework.amqp.core.DirectExchange;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.core.QueueBuilder;

import lombok.AccessLevel;
import lombok.NoArgsConstructor;

/**
 * Single definition of the RabbitMQ topology shared by {@code transaction-management-service} and
 * {@code user-wallet-service}.
 *
 * <pre>
 * transaction-management-service ──(command)──&gt; user-wallet.movement-commands ──&gt; user-wallet-service
 * user-wallet-service ──(result)──&gt; transaction-management.movement-results ──&gt; transaction-management-service
 * </pre>
 *
 * <p>How a full queue is handled (see {@link RoutePublisher} and {@link DeadLetterReplayer}):
 * <ol>
 *   <li>The size limit of a main queue is a RabbitMQ <b>policy</b> created in the management console
 *       ({@code max-length} + {@code overflow=reject-publish}). The application never sets it.</li>
 *   <li>When the queue is full the broker refuses the new message. The sender tries 5 times, then publishes the
 *       message itself in the dead letter queue (DLQ) of the route.</li>
 *   <li>At a regular interval, the sender takes the messages of its DLQ and sends them to the main queue again
 *       (5 attempts per message and per run, without checking whether the main queue is full). A message that
 *       waited longer than the queue grace period gets new tokens first.</li>
 * </ol>
 *
 * <p>The main queues have NO dead letter exchange: a message rejected by a consumer (invalid token, malformed
 * message) is dropped by RabbitMQ and logged at ERROR level by the listener. The DLQs only contain overflow messages.
 *
 * <p>The name of a DLQ deliberately does NOT contain the name of its main queue: a policy pattern is a regular
 * expression, so a pattern selecting the main queue could otherwise select its DLQ too.
 */
@NoArgsConstructor(access = AccessLevel.PRIVATE)
public final class MessagingTopology {

    public static final String EVENTS_EXCHANGE = "kobapay.events";

    /** Main queue of the wallet movement commands, consumed by user-wallet-service. */
    public static final String MOVEMENT_COMMAND_QUEUE = "user-wallet.movement-commands";
    /** DLQ of the command queue, filled and emptied by transaction-management-service (the sender). */
    public static final String MOVEMENT_COMMAND_DEAD_LETTER_QUEUE = "transaction-management.movement-commands.dlq";

    /** Main queue of the wallet movement results, consumed by transaction-management-service. */
    public static final String MOVEMENT_RESULT_QUEUE = "transaction-management.movement-results";
    /** DLQ of the result queue, filled and emptied by user-wallet-service (the sender). */
    public static final String MOVEMENT_RESULT_DEAD_LETTER_QUEUE = "user-wallet.movement-results.dlq";

    public static final String MOVEMENT_COMMAND_ROUTING_KEY = "wallet.movement.command";
    public static final String MOVEMENT_RESULT_ROUTING_KEY = "wallet.movement.result";

    /**
     * Exchange, queues and bindings of the whole messaging flow. Both services declare the same content: declaring a
     * queue twice is only legal when its arguments are identical, so they must never be written anywhere else.
     *
     * @return a {@link Declarables} bean content: RabbitAdmin declares everything it holds at startup
     */
    public static Declarables declarables() {
        DirectExchange eventsExchange = new DirectExchange(EVENTS_EXCHANGE, true, false);

        Queue commandQueue = QueueBuilder.durable(MOVEMENT_COMMAND_QUEUE).build();
        Queue commandDeadLetterQueue = QueueBuilder.durable(MOVEMENT_COMMAND_DEAD_LETTER_QUEUE).build();
        Queue resultQueue = QueueBuilder.durable(MOVEMENT_RESULT_QUEUE).build();
        Queue resultDeadLetterQueue = QueueBuilder.durable(MOVEMENT_RESULT_DEAD_LETTER_QUEUE).build();

        Binding commandBinding = BindingBuilder.bind(commandQueue)
                .to(eventsExchange).with(MOVEMENT_COMMAND_ROUTING_KEY);
        Binding resultBinding = BindingBuilder.bind(resultQueue)
                .to(eventsExchange).with(MOVEMENT_RESULT_ROUTING_KEY);

        // The DLQs need no binding: the application publishes to them through the default exchange (queue name).
        return new Declarables(
                eventsExchange,
                commandQueue, commandDeadLetterQueue,
                resultQueue, resultDeadLetterQueue,
                commandBinding, resultBinding);
    }

    /** Route of the commands, used by transaction-management-service (the sender). */
    public static DeadLetterRoute commandRetryRoute() {
        return new DeadLetterRoute(MOVEMENT_COMMAND_QUEUE, MOVEMENT_COMMAND_DEAD_LETTER_QUEUE,
                EVENTS_EXCHANGE, MOVEMENT_COMMAND_ROUTING_KEY);
    }

    /** Route of the results, used by user-wallet-service (the sender). */
    public static DeadLetterRoute resultRetryRoute() {
        return new DeadLetterRoute(MOVEMENT_RESULT_QUEUE, MOVEMENT_RESULT_DEAD_LETTER_QUEUE,
                EVENTS_EXCHANGE, MOVEMENT_RESULT_ROUTING_KEY);
    }
}
