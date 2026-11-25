package ci.architectjuniors.kobapay.transmngt.configuration;

import org.springframework.amqp.core.Declarables;
import org.springframework.amqp.rabbit.config.SimpleRabbitListenerContainerFactory;
import org.springframework.amqp.rabbit.connection.ConnectionFactory;
import org.springframework.amqp.support.converter.JacksonJsonMessageConverter;
import org.springframework.boot.amqp.autoconfigure.SimpleRabbitListenerContainerFactoryConfigurer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import ci.architectjuniors.kobapay.common.messaging.MessagingTopology;

@Configuration
public class RabbitMqConfiguration {

    /**
     * Exchanges, main queues, dead letter queues and bindings, shared with user-wallet-service. The maximum length
     * of the main queues is a RabbitMQ policy, not an application setting.
     */
    @Bean
    Declarables kobaPayTopology() {
        return MessagingTopology.declarables();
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
