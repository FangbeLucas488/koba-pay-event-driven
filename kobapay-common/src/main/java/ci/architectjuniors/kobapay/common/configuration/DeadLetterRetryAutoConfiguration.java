package ci.architectjuniors.kobapay.common.configuration;

import org.springframework.amqp.rabbit.connection.ConnectionFactory;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository;

import ci.architectjuniors.kobapay.common.messaging.BearerTokenPreProcessor;
import ci.architectjuniors.kobapay.common.messaging.DeadLetterReplayer;
import ci.architectjuniors.kobapay.common.messaging.DeadLetterRetryProperties;
import ci.architectjuniors.kobapay.common.messaging.DeadLetterRetryScheduler;
import ci.architectjuniors.kobapay.common.messaging.DeadLetterRoute;
import ci.architectjuniors.kobapay.common.messaging.RoutePublisher;
import ci.architectjuniors.kobapay.common.security.KeycloakJwtAuthenticationConverter;
import ci.architectjuniors.kobapay.common.security.MessageAuthenticator;
import ci.architectjuniors.kobapay.common.security.ServiceTokenProperties;
import ci.architectjuniors.kobapay.common.security.ServiceTokenProvider;

/**
 * Wires the publication and the dead letter retry of a service. Every service that depends on kobapay-common must
 * declare a {@link DeadLetterRoute} bean, i.e. the route of the messages that service sends. (No
 * {@code @ConditionalOnBean} on purpose: that condition depends on bean registration order and silently removed
 * {@code RoutePublisher}.)
 *
 * <p>The retry job does not start with {@code koba-pay.messaging.retry.enabled=false} (publishing is not affected).
 */
@AutoConfiguration
@EnableConfigurationProperties(DeadLetterRetryProperties.class)
public class DeadLetterRetryAutoConfiguration {

    private static final String SERVICE_CLIENT_REGISTRATION_ID = "keycloak-service";

    /** Publishes to the main queue with broker confirmation. */
    @Bean
    RoutePublisher routePublisher(RabbitTemplate rabbitTemplate, DeadLetterRoute route) {
        return new RoutePublisher(rabbitTemplate, route);
    }

    /**
     * The retry only moves the messages of the DLQ to the main queue. The tokens of those messages (genuine? too old?
     * to renew?) are handled by a {@link BearerTokenPreProcessor} wrapped around that move.
     */
    @Bean
    DeadLetterReplayer deadLetterReplayer(
            DeadLetterRoute route,
            RoutePublisher routePublisher,
            DeadLetterRetryProperties properties,
            ConnectionFactory connectionFactory,
            ServiceTokenProperties tokenProperties,
            KeycloakJwtAuthenticationConverter converter,
            ClientRegistrationRepository registrations,
            ServiceTokenProvider serviceTokenProvider) {
        // The messages of the DLQ were published by this service: their tokens belong to its own Keycloak client.
        String ownClientId = registrations.findByRegistrationId(SERVICE_CLIENT_REGISTRATION_ID).getClientId();
        MessageAuthenticator ownTokens = MessageAuthenticator.fromProperties(tokenProperties.forClient(ownClientId), converter);
        // Not a bean on purpose: the consumer BearerTokenPreProcessor of the service is the one the container factory injects.
        BearerTokenPreProcessor tokenPreProcessor = BearerTokenPreProcessor.renewing(ownTokens, serviceTokenProvider);
        return new DeadLetterReplayer(route, routePublisher, properties, connectionFactory, tokenPreProcessor);
    }

    /** The scheduler and the stop point of the retry job. */
    @Bean
    DeadLetterRetryScheduler deadLetterRetryScheduler(DeadLetterReplayer replayer, DeadLetterRetryProperties properties) {
        return new DeadLetterRetryScheduler(replayer, properties);
    }
}
