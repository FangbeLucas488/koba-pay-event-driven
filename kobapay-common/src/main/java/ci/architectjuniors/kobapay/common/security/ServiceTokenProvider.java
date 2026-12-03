package ci.architectjuniors.kobapay.common.security;

import org.springframework.security.authentication.AuthenticationServiceException;
import org.springframework.security.oauth2.client.registration.ClientRegistration;
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository;
import org.springframework.security.oauth2.core.OAuth2AuthorizationException;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import ci.architectjuniors.kobapay.common.security.KeycloakTokenEndpointClient.TokenRequestRejectedException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

/**
 * The only class that asks Keycloak for tokens on behalf of a service ({@code client_credentials} and
 * {@code refresh_token} grants). The client registration (client id, secret, token endpoint) comes from
 * {@code spring.security.oauth2.client.*}.
 *
 * <ul>
 *   <li>{@link #newMessageTokens()}: a NEW pair for ONE message. A refresh token is single-use (the realm revokes
 *       it once exchanged), so two messages must never share one;</li>
 *   <li>{@link #renewTokens(String)}: replaces the tokens of a message that waited too long in a queue. Called by
 *       {@code BearerTokenPreProcessor}, which decides when it is needed.</li>
 * </ul>
 */
@Slf4j
@RequiredArgsConstructor
public class ServiceTokenProvider {

    private static final String REGISTRATION_ERROR_CODE = "keycloak_unavailable";

    private final KeycloakTokenEndpointClient tokenClient;

    /** Builds a provider that is not tied to an HTTP request, so it also works in message listener threads. */
    public static ServiceTokenProvider create(ClientRegistrationRepository registrations, String registrationId) {
        ClientRegistration registration = registrations.findByRegistrationId(registrationId);
        if (registration == null) {
            throw new IllegalStateException("Unknown OAuth2 client registration: " + registrationId);
        }
        return new ServiceTokenProvider(new KeycloakTokenEndpointClient(RestClient.create(), registration));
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
     * Gives a message new tokens: its refresh token is exchanged for a new pair; when the message has none, or
     * Keycloak refuses it (it has a limited lifetime too), a brand new pair is requested with the service
     * credentials, so the message is never stuck.
     *
     * @param refreshToken refresh token of the message, {@code null} when it has none
     * @throws AuthenticationServiceException if Keycloak could not grant tokens: not the message's fault, keep it
     *                                        and try again later
     */
    public ServiceTokens renewTokens(String refreshToken) {
        try {
            return refreshOrRequestNew(refreshToken);
        } catch (RestClientException | OAuth2AuthorizationException keycloakUnavailable) {
            throw new AuthenticationServiceException("Keycloak did not grant new tokens", keycloakUnavailable);
        }
    }

    private ServiceTokens refreshOrRequestNew(String refreshToken) {
        if (refreshToken == null) {
            log.warn("A message has no refresh token: requesting a new pair");
            return newMessageTokens();
        }
        try {
            return tokenClient.refresh(refreshToken);
        } catch (TokenRequestRejectedException refused) {
            log.warn("Refresh token of a message refused by Keycloak ({}): requesting a new pair", refused.getMessage());
            return newMessageTokens();
        }
    }
}
