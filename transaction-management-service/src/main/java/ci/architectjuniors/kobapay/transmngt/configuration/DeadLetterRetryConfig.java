package ci.architectjuniors.kobapay.transmngt.configuration;

import java.util.List;

import org.springframework.amqp.rabbit.connection.ConnectionFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository;

import ci.architectjuniors.kobapay.common.messaging.DeadLetterReplayer;
import ci.architectjuniors.kobapay.common.messaging.DeadLetterRetryJob;
import ci.architectjuniors.kobapay.common.messaging.DeadLetterRetryProperties;
import ci.architectjuniors.kobapay.common.messaging.MessagingTopology;
import ci.architectjuniors.kobapay.common.messaging.OwnTokenRefresher;
import ci.architectjuniors.kobapay.common.security.KeycloakJwtAuthenticationConverter;
import ci.architectjuniors.kobapay.common.security.ServiceTokenProperties;
import ci.architectjuniors.kobapay.common.security.ServiceTokenProvider;

/**
 * Moves the wallet movement commands dead letter queue back to its main queue once the main queue has been
 * drained. Disable with {@code koba-pay.messaging.retry.enabled=false}.
 */
@Configuration
@EnableConfigurationProperties(DeadLetterRetryProperties.class)
@ConditionalOnProperty(prefix = "koba-pay.messaging.retry", name = "enabled", havingValue = "true",
        matchIfMissing = true)
public class DeadLetterRetryConfig {

    private static final String OWN_REGISTRATION_ID = "keycloak-service";

    @Bean
    DeadLetterRetryJob deadLetterRetryJob(ConnectionFactory connectionFactory,
            ServiceTokenProperties tokenProperties,
            KeycloakJwtAuthenticationConverter converter,
            ClientRegistrationRepository registrations,
            ServiceTokenProvider serviceTokenProvider,
            DeadLetterRetryProperties retryProperties) {
        // The tokens put in the queue by this service were issued to its own Keycloak client. The refresher is NOT
        // a bean: the consumer must keep using the authenticator that expects the other service's tokens.
        String ownClientId = registrations.findByRegistrationId(OWN_REGISTRATION_ID).getClientId();
        OwnTokenRefresher tokenRefresher = OwnTokenRefresher.create(tokenProperties, ownClientId, converter,
                serviceTokenProvider);
        DeadLetterReplayer replayer = new DeadLetterReplayer(connectionFactory, tokenRefresher, retryProperties);
        return new DeadLetterRetryJob(replayer, List.of(MessagingTopology.commandRetryRoute()), retryProperties.interval());
    }
}
