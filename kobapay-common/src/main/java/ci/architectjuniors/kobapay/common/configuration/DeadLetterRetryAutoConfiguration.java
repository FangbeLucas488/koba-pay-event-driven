package ci.architectjuniors.kobapay.common.configuration;

import org.springframework.amqp.rabbit.connection.ConnectionFactory;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository;

import ci.architectjuniors.kobapay.common.messaging.DeadLetterReplayer;
import ci.architectjuniors.kobapay.common.messaging.DeadLetterRetryProperties;
import ci.architectjuniors.kobapay.common.messaging.DeadLetterRetryScheduler;
import ci.architectjuniors.kobapay.common.messaging.DeadLetterRoute;
import ci.architectjuniors.kobapay.common.messaging.OwnTokenRefresher;
import ci.architectjuniors.kobapay.common.messaging.RoutePublisher;
import ci.architectjuniors.kobapay.common.security.KeycloakJwtAuthenticationConverter;
import ci.architectjuniors.kobapay.common.security.ServiceTokenProperties;
import ci.architectjuniors.kobapay.common.security.ServiceTokenProvider;

/**
 * Wires the full-queue handling of a service. Every service that depends on kobapay-common must declare a
 * {@link DeadLetterRoute} bean, i.e. the route of the messages that service sends. (No {@code @ConditionalOnBean}
 * on purpose: that condition depends on bean registration order and silently removed {@code RoutePublisher}.)
 *
 * <p>The retry job does not start with {@code koba-pay.messaging.retry.enabled=false} (publishing is not affected).
 */
@AutoConfiguration
@EnableConfigurationProperties(DeadLetterRetryProperties.class)
public class DeadLetterRetryAutoConfiguration {

    private static final String SERVICE_CLIENT_REGISTRATION_ID = "keycloak-service";

    /** Publishes with broker confirmation: 5 attempts on the main queue, then the dead letter queue. */
    @Bean
    RoutePublisher routePublisher(RabbitTemplate rabbitTemplate, DeadLetterRoute route) {
        return new RoutePublisher(rabbitTemplate, route);
    }

    /** Gives new tokens to a parked message whose access token is older than the queue grace period. */
    @Bean
    OwnTokenRefresher ownTokenRefresher(
            ServiceTokenProperties tokenProperties,
            KeycloakJwtAuthenticationConverter converter,
            ClientRegistrationRepository registrations,
            ServiceTokenProvider serviceTokenProvider) {
        String ownClientId = registrations.findByRegistrationId(SERVICE_CLIENT_REGISTRATION_ID).getClientId();
        return OwnTokenRefresher.create(tokenProperties, ownClientId, converter, serviceTokenProvider);
    }

    @Bean
    DeadLetterReplayer deadLetterReplayer(
            DeadLetterRoute route,
            OwnTokenRefresher tokenRefresher,
            RoutePublisher routePublisher,
            DeadLetterRetryProperties properties,
            ConnectionFactory connectionFactory) {
        return new DeadLetterReplayer(route, tokenRefresher, routePublisher, properties, connectionFactory);
    }

    /** The scheduler and the stop point of the retry job. */
    @Bean
    DeadLetterRetryScheduler deadLetterRetryScheduler(DeadLetterReplayer replayer, DeadLetterRetryProperties properties) {
        return new DeadLetterRetryScheduler(replayer, properties);
    }
}
