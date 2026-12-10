package ci.architectjuniors.kobapay.userwallet.service.keycloak;

import java.util.Map;

import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.reactive.function.BodyInserters;
import org.springframework.web.reactive.function.client.WebClient;
import org.springframework.web.reactive.function.client.WebClientException;
import org.springframework.web.reactive.function.client.WebClientResponseException;

import ci.architectjuniors.kobapay.userwallet.configuration.properties.KeycloakProperties;
import ci.architectjuniors.kobapay.userwallet.exception.InvalidCredentialsException;
import ci.architectjuniors.kobapay.userwallet.exception.KeycloakException;
import lombok.RequiredArgsConstructor;

/**
 * Password login delegated to the token endpoint of Keycloak, used only to sign
 * a new user in right after the
 * registration. Keycloak checks the password and applies its brute-force
 * protection. Login, refresh and logout of
 * the front-end go straight to Keycloak through the gateway: they never reach
 * this service.
 */
@Component
@RequiredArgsConstructor
public class KeycloakTokenClient {

    private static final ParameterizedTypeReference<Map<String, Object>> MAP = new ParameterizedTypeReference<>() {
    };
    private static final String INVALID_GRANT = "invalid_grant";

    private final WebClient webClient;
    private final KeycloakProperties properties;

    /**
     * @param username the phone number (normalized) or the email of the account
     * @throws InvalidCredentialsException wrong credentials, disabled or
     *                                     temporarily locked account
     */
    public KeycloakTokens login(String username, String password) {
        MultiValueMap<String, String> form = clientForm();
        form.add("grant_type", "password");
        form.add("username", username);
        form.add("password", password);
        try {
            return toTokens(post("/token", form));
        } catch (WebClientResponseException e) {
            if (isInvalidGrant(e)) {
                throw new InvalidCredentialsException();
            }
            throw new KeycloakException("Keycloak refused the login request: HTTP " + e.getStatusCode().value(), e);
        } catch (WebClientException e) {
            throw new KeycloakException("Keycloak unreachable during login", e);
        }
    }

    /**
     * Client credentials go in the body (client_secret_post): no escaping problem
     * with special characters.
     */
    private MultiValueMap<String, String> clientForm() {
        MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
        form.add("client_id", properties.adminClientId());
        form.add("client_secret", properties.adminClientSecret());
        return form;
    }

    private Map<String, Object> post(String endpoint, MultiValueMap<String, String> form) {
        return webClient.post().uri(properties.openIdPath() + endpoint)
                .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                .body(BodyInserters.fromFormData(form))
                .retrieve()
                .bodyToMono(MAP)
                .block();
    }

    private static boolean isInvalidGrant(WebClientResponseException e) {
        return e.getResponseBodyAsString().contains(INVALID_GRANT);
    }

    private static KeycloakTokens toTokens(Map<String, Object> body) {
        if (body == null || !(body.get("access_token") instanceof String access)
                || !(body.get("refresh_token") instanceof String refresh)) {
            throw new KeycloakException("Unexpected token response from Keycloak", null);
        }
        long expiresIn = body.get("expires_in") instanceof Number n ? n.longValue() : 0L;
        return new KeycloakTokens(access, refresh, expiresIn);
    }
}
