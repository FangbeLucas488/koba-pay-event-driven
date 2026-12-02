package ci.architectjuniors.kobapay.userwallet.configuration;

import org.springframework.amqp.core.Declarables;
import org.springframework.amqp.rabbit.config.SimpleRabbitListenerContainerFactory;
import org.springframework.amqp.rabbit.connection.ConnectionFactory;
import org.springframework.amqp.support.converter.JacksonJsonMessageConverter;
import org.springframework.boot.amqp.autoconfigure.SimpleRabbitListenerContainerFactoryConfigurer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;

import ci.architectjuniors.kobapay.common.configuration.DeadLetterRetryAutoConfiguration;
import ci.architectjuniors.kobapay.common.messaging.BearerTokenPreProcessor;
import ci.architectjuniors.kobapay.common.messaging.DeadLetterRoute;
import ci.architectjuniors.kobapay.common.messaging.MessagingTopology;
import ci.architectjuniors.kobapay.common.security.MessageAuthenticator;

/**
 * {@code @Import} loads the dead letter retry beans (RoutePublisher, replayer, scheduler) explicitly, so they do not
 * depend on the auto-configuration discovery of the shared library.
 *
 * <p>The listeners reject a failing message WITHOUT requeue ({@code defaultRequeueRejected=false}): RabbitMQ then
 * dead-letters it (see {@code MessagingTopology}) and the retry of the sender puts it back later.
 */
@Configuration
@Import(DeadLetterRetryAutoConfiguration.class)
public class RabbitMqConfiguration {

    /** Scope that every command sent by transaction-management-service must carry. */
    private static final String COMMAND_SCOPE = "command:publish";

    /**
     * Exchanges, main queues, dead letter queues and bindings, shared with transaction-management-service. The
     * maximum length of the main queues is a RabbitMQ policy, not an application setting.
     */
    @Bean
    Declarables kobaPayTopology() {
        return MessagingTopology.declarables();
    }

    /** The queues this service SENDS to: enables the full-queue handling of kobapay-common. */
    @Bean
    DeadLetterRoute deadLetterRoute() {
        return MessagingTopology.resultRetryRoute();
    }

    @Bean
    JacksonJsonMessageConverter rabbitMessageConverter() {
        return new JacksonJsonMessageConverter();
    }

    /** Authenticates every incoming command (token + scope) before the listener method is called. */
    @Bean
    BearerTokenPreProcessor bearerTokenPreProcessor(MessageAuthenticator messageAuthenticator) {
        return new BearerTokenPreProcessor(messageAuthenticator, COMMAND_SCOPE);
    }

    @Bean
    SimpleRabbitListenerContainerFactory rabbitListenerContainerFactory(
            SimpleRabbitListenerContainerFactoryConfigurer configurer,
            ConnectionFactory connectionFactory,
            BearerTokenPreProcessor bearerTokenPreProcessor) {
        SimpleRabbitListenerContainerFactory factory = new SimpleRabbitListenerContainerFactory();
        configurer.configure(factory, connectionFactory);
        factory.setAdviceChain(bearerTokenPreProcessor);
        // A failed message is dead-lettered by RabbitMQ, not redelivered at once (it would loop without any pause).
        factory.setDefaultRequeueRejected(false);
        return factory;
    }
}
