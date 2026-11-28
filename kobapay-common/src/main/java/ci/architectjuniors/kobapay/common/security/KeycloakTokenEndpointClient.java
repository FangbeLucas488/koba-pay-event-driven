package ci.architectjuniors.kobapay.common.security;

import java.time.Duration;
import java.time.Instant;
import java.util.Map;

import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.MediaType;
import org.springframework.security.oauth2.client.registration.ClientRegistration;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import lombok.extern.slf4j.Slf4j;

/**
 * Calls the Keycloak token endpoint for the two grants a service needs: {@code client_credentials} and
 * {@code refresh_token}.
 *
 * <p>The OAuth2 client of Spring Security is deliberately not used here: it throws the refresh token of a
 * {@code client_credentials} response away, and the retry needs it.
 *
 * <p>Keycloak only returns a refresh token for a {@code client_credentials} grant when the client has the option
 * "Use refresh tokens for client credentials grant" turned on (see {@code keycloak/kobapay-realm.json}).
 */
@Slf4j
public class KeycloakTokenEndpointClient {

    private static final ParameterizedTypeReference<Map<String, Object>> JSON_OBJECT = new ParameterizedTypeReference<>() { };

    private final RestClient restClient;
    private final String tokenUri;
    private final String clientId;
    private final String clientSecret;

    public KeycloakTokenEndpointClient(RestClient restClient, ClientRegistration registration) {
        this.restClient = restClient;
        this.tokenUri = registration.getProviderDetails().getTokenUri();
        this.clientId = registration.getClientId();
        this.clientSecret = registration.getClientSecret();
    }

    /** Obtains a brand new access token (and refresh token, if the client is allowed one). */
    public ServiceTokens clientCredentials() throws TokenRequestRejectedException {
        MultiValueMap<String, String> form = baseForm("client_credentials");
        return request(form);
    }

    /**
     * Exchanges a refresh token for a new pair of tokens.
     *
     * @throws TokenRequestRejectedException if Keycloak refused the refresh token (expired, already used, revoked)
     * @throws org.springframework.web.client.RestClientException if Keycloak could not be reached (5xx, network)
     */
    public ServiceTokens refresh(String refreshToken) throws TokenRequestRejectedException {
        MultiValueMap<String, String> form = baseForm("refresh_token");
        form.add("refresh_token", refreshToken);
        return request(form);
    }

    private MultiValueMap<String, String> baseForm(String grantType) {
        MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
        form.add("grant_type", grantType);
        form.add("client_id", clientId);
        form.add("client_secret", clientSecret);
        return form;
    }

    private ServiceTokens request(MultiValueMap<String, String> form) throws TokenRequestRejectedException {
        Map<String, Object> body;
        try {
            body = restClient.post()
                    .uri(tokenUri)
                    .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                    .body(form)
                    .retrieve()
                    .body(JSON_OBJECT);
        } catch (HttpClientErrorException rejected) {
            // 4xx: Keycloak answered and said no. 5xx and network errors stay RestClientException (unavailable).
            throw new TokenRequestRejectedException("Keycloak rejected the " + form.getFirst("grant_type")
                    + " request: " + rejected.getStatusCode(), rejected);
        }
        if (body == null || !(body.get("access_token") instanceof String accessToken)) {
            throw new RestClientException("Keycloak answered without an access token");
        }
        String refreshToken = body.get("refresh_token") instanceof String value ? value : null;
        long expiresIn = body.get("expires_in") instanceof Number seconds ? seconds.longValue() : 0L;
        return new ServiceTokens(accessToken, refreshToken, Instant.now().plus(Duration.ofSeconds(expiresIn)));
    }

    /** Keycloak understood the request and refused it (HTTP 4xx), as opposed to being unreachable. */
    public static class TokenRequestRejectedException extends Exception {
        public TokenRequestRejectedException(String message, Throwable cause) {
            super(message, cause);
        }
    }
}
