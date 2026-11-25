package ci.architectjuniors.kobapay.transmngt.configuration;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository;

import ci.architectjuniors.kobapay.common.security.KeycloakJwtAuthenticationConverter;
import ci.architectjuniors.kobapay.common.security.MessageAuthenticator;
import ci.architectjuniors.kobapay.common.security.ServiceTokenProperties;
import ci.architectjuniors.kobapay.common.security.ServiceTokenProvider;

/**
 * OAuth2 setup of the inter-service messages: authentication of the messages sent by user-wallet-service (wallet movement results). The JWT is read from
 * the {@code Authorization} header and validated by Spring Security; its decoder is kept private on purpose: a
 * second {@code JwtDecoder} bean would replace the one that validates user tokens.
 */
@Configuration
@EnableConfigurationProperties(ServiceTokenProperties.class)
public class ServiceTokenConfig {

    @Bean
    MessageAuthenticator messageAuthenticator(ServiceTokenProperties properties,
            KeycloakJwtAuthenticationConverter converter) {
        return MessageAuthenticator.fromProperties(properties, converter);
    }

    /**
     * JWT sent with the wallet movement commands. The Keycloak client registration
     * ({@code spring.security.oauth2.client.registration.keycloak-service}) authenticates this service.
     */
    @Bean
    ServiceTokenProvider serviceTokenProvider(ClientRegistrationRepository registrations) {
        return ServiceTokenProvider.create(registrations, "keycloak-service");
    }
}
