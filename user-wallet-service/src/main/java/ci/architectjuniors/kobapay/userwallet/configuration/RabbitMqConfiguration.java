package ci.architectjuniors.kobapay.userwallet.configuration;

import org.springframework.amqp.core.Declarables;
import org.springframework.amqp.support.converter.JacksonJsonMessageConverter;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import ci.architectjuniors.kobapay.common.messaging.MessagingTopology;

@Configuration
public class RabbitMqConfiguration {

    /**
     * Exchanges, main queues, dead letter queues and bindings, shared with transaction-management-service. The
     * maximum length of the main queues is a RabbitMQ policy, not an application setting.
     */
    @Bean
    Declarables kobaPayTopology() {
        return MessagingTopology.declarables();
    }

    @Bean
    JacksonJsonMessageConverter rabbitMessageConverter() {
        return new JacksonJsonMessageConverter();
    }
}
