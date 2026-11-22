package ci.architectjuniors.kobapay.userwallet.configuration;

import org.springframework.amqp.core.Binding;
import org.springframework.amqp.core.BindingBuilder;
import org.springframework.amqp.core.DirectExchange;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.core.QueueBuilder;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.amqp.support.converter.JacksonJsonMessageConverter;
import org.springframework.context.annotation.Bean;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

import ci.architectjuniors.kobapay.userwallet.configuration.properties.MessagingProperties;

@Configuration
@EnableScheduling
@EnableConfigurationProperties(MessagingProperties.class)
public class RabbitMqConfiguration {

    public static final String EXCHANGE = "kobapay.events";
    public static final String MOVEMENT_COMMAND_QUEUE = "user-wallet.movement-commands";
    public static final String MOVEMENT_COMMAND_ROUTING_KEY = "wallet.movement.command";
    public static final String MOVEMENT_RESULT_ROUTING_KEY = "wallet.movement.result";
    /**
     * Parking queue of the results the result queue kept refusing. Its name must
     * NOT contain the name of the result
     * queue ("transaction-management.movement-results"), so that a RabbitMQ policy
     * (regex, not anchored) limiting
     * that queue never applies to it.
     */
    public static final String MOVEMENT_RESULT_DEAD_LETTER_QUEUE = "user-wallet.movement-results.dlq";

    @Bean
    DirectExchange kobaPayEventsExchange() {
        return new DirectExchange(EXCHANGE, true, false);
    }

    @Bean
    Queue walletMovementCommandQueue() {
        return QueueBuilder.durable(MOVEMENT_COMMAND_QUEUE).build();
    }

    @Bean
    Queue walletMovementResultDeadLetterQueue() {
        // Plain durable queue, no max length: it is the overflow area. Reached through
        // the default exchange.
        return QueueBuilder.durable(MOVEMENT_RESULT_DEAD_LETTER_QUEUE).build();
    }

    @Bean
    Binding walletMovementCommandBinding(@Qualifier("walletMovementCommandQueue") Queue walletMovementCommandQueue,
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