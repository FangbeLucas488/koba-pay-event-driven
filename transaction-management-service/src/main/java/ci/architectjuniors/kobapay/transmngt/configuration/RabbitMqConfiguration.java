package ci.architectjuniors.kobapay.transmngt.configuration;

import org.springframework.amqp.core.Binding;
import org.springframework.amqp.core.BindingBuilder;
import org.springframework.amqp.core.DirectExchange;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.core.QueueBuilder;
import org.springframework.amqp.rabbit.config.SimpleRabbitListenerContainerFactory;
import org.springframework.amqp.rabbit.connection.ConnectionFactory;
import org.springframework.amqp.support.converter.JacksonJsonMessageConverter;
import org.springframework.boot.amqp.autoconfigure.SimpleRabbitListenerContainerFactoryConfigurer;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Bean;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

import ci.architectjuniors.kobapay.transmngt.configuration.properties.MessagingProperties;

@Configuration
@EnableScheduling
@EnableConfigurationProperties(MessagingProperties.class)
public class RabbitMqConfiguration {

    public static final String EXCHANGE = "kobapay.events";
    public static final String MOVEMENT_COMMAND_QUEUE = "user-wallet.movement-commands";
    /**
     * Parking queue of the commands the main queue kept refusing. Its name must NOT
     * contain the name of the main
     * queue, so that a RabbitMQ policy (regex, not anchored) limiting the main
     * queue never applies to it.
     */
    public static final String MOVEMENT_COMMAND_DEAD_LETTER_QUEUE = "transaction-management.movement-commands.dlq";
    public static final String MOVEMENT_RESULT_QUEUE = "transaction-management.movement-results";
    public static final String MOVEMENT_COMMAND_ROUTING_KEY = "wallet.movement.command";
    public static final String MOVEMENT_RESULT_ROUTING_KEY = "wallet.movement.result";

    @Bean
    DirectExchange kobaPayEventsExchange() {
        return new DirectExchange(EXCHANGE, true, false);
    }

    @Bean
    Queue transactionMovementResultQueue() {
        return QueueBuilder.durable(MOVEMENT_RESULT_QUEUE).build();
    }

    @Bean
    Queue walletMovementCommandQueue() {
        return QueueBuilder.durable(MOVEMENT_COMMAND_QUEUE).build();
    }

    @Bean
    Queue walletMovementCommandDeadLetterQueue() {
        // Plain durable queue, no max length: it is the overflow area. Reached through
        // the default exchange.
        return QueueBuilder.durable(MOVEMENT_COMMAND_DEAD_LETTER_QUEUE).build();
    }

    @Bean
    Binding walletMovementCommandBinding(@Qualifier("walletMovementCommandQueue") Queue walletMovementCommandQueue,
            DirectExchange kobaPayEventsExchange) {
        return BindingBuilder.bind(walletMovementCommandQueue)
                .to(kobaPayEventsExchange)
                .with(MOVEMENT_COMMAND_ROUTING_KEY);
    }

    @Bean
    Binding transactionMovementResultBinding(
            @Qualifier("transactionMovementResultQueue") Queue transactionMovementResultQueue,
            DirectExchange kobaPayEventsExchange) {
        return BindingBuilder.bind(transactionMovementResultQueue)
                .to(kobaPayEventsExchange)
                .with(MOVEMENT_RESULT_ROUTING_KEY);
    }

    @Bean
    JacksonJsonMessageConverter rabbitMessageConverter() {
        return new JacksonJsonMessageConverter();
    }

    @Bean
    SimpleRabbitListenerContainerFactory rabbitListenerContainerFactory(
            SimpleRabbitListenerContainerFactoryConfigurer configurer,
            ConnectionFactory connectionFactory) {
        SimpleRabbitListenerContainerFactory factory = new SimpleRabbitListenerContainerFactory();
        configurer.configure(factory, connectionFactory);
        factory.setDefaultRequeueRejected(true);
        return factory;
    }
}