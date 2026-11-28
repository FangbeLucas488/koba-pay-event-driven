package ci.architectjuniors.kobapay.common.security;

import java.time.Duration;
import java.time.Instant;

import org.springframework.security.oauth2.client.registration.ClientRegistration;
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository;
import org.springframework.security.oauth2.core.OAuth2AuthorizationException;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.web.client.RestClient;

import ci.architectjuniors.kobapay.common.security.KeycloakTokenEndpointClient.TokenRequestRejectedException;
import lombok.RequiredArgsConstructor;

/**
 * Obtains the tokens a service sends with its RabbitMQ messages ({@code client_credentials} grant against Keycloak).
 * The client registration (client id, secret, token endpoint) comes from {@code spring.security.oauth2.client.*}.
 *
 * <p>Two usages:
 * <ul>
 *   <li>{@link #newMessageTokens()}: a NEW pair for ONE message. A refresh token is single-use (the realm revokes
 *       it once exchanged), so two messages must never share one;</li>
 *   <li>{@link #serviceToken()}: an access token only, cached until it is about to expire.</li>
 * </ul>
 */
@RequiredArgsConstructor
public class ServiceTokenProvider {

    private static final String REGISTRATION_ERROR_CODE = "keycloak_unavailable";
    private static final Duration EXPIRY_MARGIN = Duration.ofSeconds(30);

    private final KeycloakTokenEndpointClient tokenClient;
    private volatile ServiceTokens cached;

    /** Builds a provider that is not tied to an HTTP request, so it also works in message listener threads. */
    public static ServiceTokenProvider create(ClientRegistrationRepository registrations, String registrationId) {
        ClientRegistration registration = registrations.findByRegistrationId(registrationId);
        if (registration == null) {
            throw new IllegalStateException("Unknown OAuth2 client registration: " + registrationId);
        }
        return new ServiceTokenProvider(new KeycloakTokenEndpointClient(RestClient.create(), registration));
    }

    /** Returns a valid access token (JWT) granted to this service by Keycloak, reused until it nearly expires. */
    public String serviceToken() {
        ServiceTokens current = cached;
        if (current == null || current.accessExpiresAt().isBefore(Instant.now().plus(EXPIRY_MARGIN))) {
            current = newMessageTokens();
            cached = current;
        }
        return current.accessToken();
    }

    /**
     * Asks Keycloak for a new pair of tokens (never cached).
     *
     * @throws OAuth2AuthorizationException if Keycloak refuses or cannot be reached
     */
    public ServiceTokens newMessageTokens() {
        try {
            return tokenClient.clientCredentials();
        } catch (TokenRequestRejectedException | RuntimeException failure) {
            throw new OAuth2AuthorizationException(new OAuth2Error(REGISTRATION_ERROR_CODE, failure.getMessage(), null),
                    failure);
        }
    }

    /**
     * Exchanges the refresh token of a message for a new pair of tokens.
     *
     * @throws TokenRequestRejectedException if Keycloak refused the refresh token (expired, already used...)
     * @throws org.springframework.web.client.RestClientException if Keycloak could not be reached
     */
    public ServiceTokens refresh(String refreshToken) throws TokenRequestRejectedException {
        return tokenClient.refresh(refreshToken);
    }
}
