package ci.architectjuniors.kobapay.userwallet.configuration;

import org.springframework.amqp.core.Binding;
import org.springframework.amqp.core.BindingBuilder;
import org.springframework.amqp.core.DirectExchange;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.core.QueueBuilder;
import org.springframework.amqp.support.converter.JacksonJsonMessageConverter;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class RabbitMqConfiguration {

    public static final String EXCHANGE = "kobapay.events";
    public static final String MOVEMENT_COMMAND_QUEUE = "user-wallet.movement-commands";
    public static final String MOVEMENT_COMMAND_ROUTING_KEY = "wallet.movement.command";
    public static final String MOVEMENT_RESULT_ROUTING_KEY = "wallet.movement.result";

    @Bean
    DirectExchange kobaPayEventsExchange() {
        return new DirectExchange(EXCHANGE, true, false);
    }

    @Bean
    Queue walletMovementCommandQueue() {
        return QueueBuilder.durable(MOVEMENT_COMMAND_QUEUE).build();
    }

    @Bean
    Binding walletMovementCommandBinding(Queue walletMovementCommandQueue,
                                         DirectExchange kobaPayEventsExchange) {
        return BindingBuilder.bind(walletMovementCommandQueue)
                .to(kobaPayEventsExchange)
                .with(MOVEMENT_COMMAND_ROUTING_KEY);
    }

    @Bean
    JacksonJsonMessageConverter rabbitMessageConverter() {
        return new JacksonJsonMessageConverter();
    }
}
