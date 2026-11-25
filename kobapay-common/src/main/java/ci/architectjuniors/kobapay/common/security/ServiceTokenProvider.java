package ci.architectjuniors.kobapay.common.security;

import org.springframework.security.oauth2.client.AuthorizedClientServiceOAuth2AuthorizedClientManager;
import org.springframework.security.oauth2.client.InMemoryOAuth2AuthorizedClientService;
import org.springframework.security.oauth2.client.OAuth2AuthorizeRequest;
import org.springframework.security.oauth2.client.OAuth2AuthorizedClient;
import org.springframework.security.oauth2.client.OAuth2AuthorizedClientManager;
import org.springframework.security.oauth2.client.OAuth2AuthorizedClientProviderBuilder;
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository;

import lombok.RequiredArgsConstructor;

/**
 * Obtains the JWT a service sends with its RabbitMQ messages, using the OAuth2 client of Spring Security
 * ({@code client_credentials} grant against Keycloak). The client registration (client id, secret, token endpoint)
 * comes from {@code spring.security.oauth2.client.*}.
 *
 * <p>The OAuth2 client keeps the token and asks Keycloak for a new one only when it is about to expire, so calling
 * {@link #serviceToken()} for every message does not call Keycloak every time.
 */
@RequiredArgsConstructor
public class ServiceTokenProvider {

    private final OAuth2AuthorizedClientManager clientManager;
    private final String registrationId;

    /** Builds a provider that is not tied to an HTTP request, so it also works in message listener threads. */
    public static ServiceTokenProvider create(ClientRegistrationRepository registrations, String registrationId) {
        AuthorizedClientServiceOAuth2AuthorizedClientManager manager =
                new AuthorizedClientServiceOAuth2AuthorizedClientManager(registrations,
                        new InMemoryOAuth2AuthorizedClientService(registrations));
        manager.setAuthorizedClientProvider(OAuth2AuthorizedClientProviderBuilder.builder()
                .clientCredentials()
                .build());
        return new ServiceTokenProvider(manager, registrationId);
    }

    /** Returns a valid access token (JWT) granted to this service by Keycloak. */
    public String serviceToken() {
        OAuth2AuthorizeRequest request = OAuth2AuthorizeRequest.withClientRegistrationId(registrationId)
                .principal(registrationId)
                .build();
        OAuth2AuthorizedClient client = clientManager.authorize(request);
        if (client == null) {
            throw new IllegalStateException("Keycloak did not grant a token to the client " + registrationId);
        }
        return client.getAccessToken().getTokenValue();
    }
}
