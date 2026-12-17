package ci.architectjuniors.kobapay.gateway.configuration;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.oauth2.client.AuthorizedClientServiceReactiveOAuth2AuthorizedClientManager;
import org.springframework.security.oauth2.client.InMemoryReactiveOAuth2AuthorizedClientService;
import org.springframework.security.oauth2.client.ReactiveOAuth2AuthorizedClientManager;
import org.springframework.security.oauth2.client.registration.ReactiveClientRegistrationRepository;

/**
 * Makes the {@code TokenRelay} filter available. Spring Cloud Gateway creates it only when a
 * {@link ReactiveOAuth2AuthorizedClientManager} exists, so the manager is declared here explicitly instead of relying
 * on what auto-configuration happens to provide.
 *
 * <p>{@code TokenRelay} adds {@code Authorization: Bearer <access token>} to the request sent to the service when the
 * user came through an OAuth2 login session. A request that already carries a Bearer token (the case of the Angular
 * client) keeps its {@code Authorization} header untouched: Spring Cloud Gateway forwards it as it is.
 */
@Configuration
public class TokenRelayConfig {

    @Bean
    ReactiveOAuth2AuthorizedClientManager authorizedClientManager(ReactiveClientRegistrationRepository registrations) {
        return new AuthorizedClientServiceReactiveOAuth2AuthorizedClientManager(
                registrations, new InMemoryReactiveOAuth2AuthorizedClientService(registrations));
    }
}
