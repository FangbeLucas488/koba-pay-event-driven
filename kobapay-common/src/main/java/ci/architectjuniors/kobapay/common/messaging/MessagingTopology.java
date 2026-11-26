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
 * <p>Each main queue is attached to its own dead letter queue (DLQ) through the dead letter exchange
 * ({@code x-dead-letter-exchange} / {@code x-dead-letter-routing-key} queue arguments). The application never limits
 * the size of a queue: the maximum length is a RabbitMQ <b>policy</b> created from the management console. When a
 * main queue overflows, or when a consumer rejects a message without requeueing it, RabbitMQ moves the message to the
 * DLQ by itself. Once the main queue has been drained, {@link DeadLetterReplayer} moves the overflowed messages back.
 *
 * <p>Both services declare the same topology from {@link #declarables()}. Declaring a queue twice is only legal when
 * the arguments are identical, so the arguments must never be written anywhere else.
 *
 * <p>The name of a DLQ deliberately does NOT contain the name of its main queue: a policy pattern is a regular
 * expression that is not anchored, so a pattern selecting the main queue would otherwise select its DLQ too.
 */
@NoArgsConstructor(access = AccessLevel.PRIVATE)
public final class MessagingTopology {

    public static final String EVENTS_EXCHANGE = "kobapay.events";
    public static final String DEAD_LETTER_EXCHANGE = "kobapay.events.dlx";

    /** Main queue of the wallet movement commands, consumed by user-wallet-service. */
    public static final String MOVEMENT_COMMAND_QUEUE = "user-wallet.movement-commands";
    /** DLQ of the command queue (transaction-management-service side). */
    public static final String MOVEMENT_COMMAND_DEAD_LETTER_QUEUE = "transaction-management.movement-commands.dlq";

    /** Main queue of the wallet movement results, consumed by transaction-management-service. */
    public static final String MOVEMENT_RESULT_QUEUE = "transaction-management.movement-results";
    /** DLQ of the result queue (user-wallet-service side). */
    public static final String MOVEMENT_RESULT_DEAD_LETTER_QUEUE = "user-wallet.movement-results.dlq";

    public static final String MOVEMENT_COMMAND_ROUTING_KEY = "wallet.movement.command";
    public static final String MOVEMENT_RESULT_ROUTING_KEY = "wallet.movement.result";
    public static final String MOVEMENT_COMMAND_DEAD_LETTER_ROUTING_KEY = "wallet.movement.command.dlq";
    public static final String MOVEMENT_RESULT_DEAD_LETTER_ROUTING_KEY = "wallet.movement.result.dlq";

    /**
     * Exchanges, queues and bindings of the whole messaging flow.
     *
     * @return a {@link Declarables} bean content: RabbitAdmin declares everything it holds at startup
     */
    public static Declarables declarables() {
        DirectExchange eventsExchange = new DirectExchange(EVENTS_EXCHANGE, true, false);
        DirectExchange deadLetterExchange = new DirectExchange(DEAD_LETTER_EXCHANGE, true, false);

        Queue commandQueue = mainQueue(MOVEMENT_COMMAND_QUEUE, MOVEMENT_COMMAND_DEAD_LETTER_ROUTING_KEY);
        Queue commandDeadLetterQueue = QueueBuilder.durable(MOVEMENT_COMMAND_DEAD_LETTER_QUEUE).build();
        Queue resultQueue = mainQueue(MOVEMENT_RESULT_QUEUE, MOVEMENT_RESULT_DEAD_LETTER_ROUTING_KEY);
        Queue resultDeadLetterQueue = QueueBuilder.durable(MOVEMENT_RESULT_DEAD_LETTER_QUEUE).build();

        Binding commandBinding = BindingBuilder.bind(commandQueue)
                .to(eventsExchange).with(MOVEMENT_COMMAND_ROUTING_KEY);
        Binding resultBinding = BindingBuilder.bind(resultQueue)
                .to(eventsExchange).with(MOVEMENT_RESULT_ROUTING_KEY);
        Binding commandDeadLetterBinding = BindingBuilder.bind(commandDeadLetterQueue)
                .to(deadLetterExchange).with(MOVEMENT_COMMAND_DEAD_LETTER_ROUTING_KEY);
        Binding resultDeadLetterBinding = BindingBuilder.bind(resultDeadLetterQueue)
                .to(deadLetterExchange).with(MOVEMENT_RESULT_DEAD_LETTER_ROUTING_KEY);

        return new Declarables(
                eventsExchange, deadLetterExchange,
                commandQueue, commandDeadLetterQueue,
                resultQueue, resultDeadLetterQueue,
                commandBinding, resultBinding,
                commandDeadLetterBinding, resultDeadLetterBinding);
    }

    /** Retry route of the commands: replayed by transaction-management-service, the sender, towards the command queue. */
    public static DeadLetterRoute commandRetryRoute() {
        return new DeadLetterRoute(MOVEMENT_COMMAND_QUEUE, MOVEMENT_COMMAND_DEAD_LETTER_QUEUE,
                EVENTS_EXCHANGE, MOVEMENT_COMMAND_ROUTING_KEY);
    }

    /** Retry route of the results: replayed by user-wallet-service, the sender, towards the result queue. */
    public static DeadLetterRoute resultRetryRoute() {
        return new DeadLetterRoute(MOVEMENT_RESULT_QUEUE, MOVEMENT_RESULT_DEAD_LETTER_QUEUE,
                EVENTS_EXCHANGE, MOVEMENT_RESULT_ROUTING_KEY);
    }

    /** Durable queue whose dead letters (overflow, rejected messages) go to the given dead letter routing key. */
    private static Queue mainQueue(String name, String deadLetterRoutingKey) {
        return QueueBuilder.durable(name)
                .deadLetterExchange(DEAD_LETTER_EXCHANGE)
                .deadLetterRoutingKey(deadLetterRoutingKey)
                .build();
    }
}
