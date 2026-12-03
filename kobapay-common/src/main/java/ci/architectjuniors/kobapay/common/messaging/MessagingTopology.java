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
 * <p>How a message reaches a dead letter queue (DLQ): the application never puts a message there. Each main queue
 * is declared with a dead letter exchange (the default exchange) and the name of its DLQ as dead letter routing key,
 * so RabbitMQ itself moves a message to the DLQ when the consumer rejects it without requeue, or when the queue limit
 * (a RabbitMQ <b>policy</b> with {@code overflow=drop-head}, never set by the application) pushes it out.
 *
 * <p>The sender only publishes to the main queue. A scheduled retry ({@link DeadLetterReplayer}) takes the messages
 * of its DLQ and puts them back in the main queue, nothing else. The tokens of a message that waited too long are
 * handled by {@link BearerTokenPreProcessor}, not by the retry.
 *
 * <p>The name of a DLQ deliberately does NOT contain the name of its main queue: a policy pattern is a regular
 * expression, so a pattern selecting the main queue could otherwise select its DLQ too.
 */
@NoArgsConstructor(access = AccessLevel.PRIVATE)
public final class MessagingTopology {

    public static final String EVENTS_EXCHANGE = "kobapay.events";
    /** Default exchange: routes a message to the queue named by its routing key. */
    private static final String DEFAULT_EXCHANGE = "";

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

        Queue commandQueue = mainQueue(MOVEMENT_COMMAND_QUEUE, MOVEMENT_COMMAND_DEAD_LETTER_QUEUE);
        Queue commandDeadLetterQueue = QueueBuilder.durable(MOVEMENT_COMMAND_DEAD_LETTER_QUEUE).build();
        Queue resultQueue = mainQueue(MOVEMENT_RESULT_QUEUE, MOVEMENT_RESULT_DEAD_LETTER_QUEUE);
        Queue resultDeadLetterQueue = QueueBuilder.durable(MOVEMENT_RESULT_DEAD_LETTER_QUEUE).build();

        Binding commandBinding = BindingBuilder.bind(commandQueue)
                .to(eventsExchange).with(MOVEMENT_COMMAND_ROUTING_KEY);
        Binding resultBinding = BindingBuilder.bind(resultQueue)
                .to(eventsExchange).with(MOVEMENT_RESULT_ROUTING_KEY);

        // The DLQs need no binding: RabbitMQ reaches them through the default exchange (queue name).
        return new Declarables(
                eventsExchange,
                commandQueue, commandDeadLetterQueue,
                resultQueue, resultDeadLetterQueue,
                commandBinding, resultBinding);
    }

    /** Main queue whose rejected or overflowing messages RabbitMQ dead-letters to {@code deadLetterQueue}. */
    private static Queue mainQueue(String name, String deadLetterQueue) {
        return QueueBuilder.durable(name)
                .deadLetterExchange(DEFAULT_EXCHANGE)
                .deadLetterRoutingKey(deadLetterQueue)
                .build();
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
