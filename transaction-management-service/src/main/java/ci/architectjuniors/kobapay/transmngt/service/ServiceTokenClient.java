package ci.architectjuniors.kobapay.transmngt.service;

import java.time.Duration;
import java.time.Instant;
import java.util.Map;

import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.reactive.function.BodyInserters;
import org.springframework.web.reactive.function.client.WebClient;

import ci.architectjuniors.kobapay.common.configuration.KeycloakServiceClientProperties;
import lombok.RequiredArgsConstructor;

/**
 * Obtains the inter-service token from Keycloak (client_credentials grant) and keeps it until shortly
 * before it expires, so that Keycloak is not called for every command.
 */
@Component
@RequiredArgsConstructor
public class ServiceTokenClient {

    private static final Duration SAFETY_MARGIN = Duration.ofSeconds(30);
    private static final Duration DEFAULT_TIMEOUT = Duration.ofSeconds(30);

    private final WebClient keycloakWebClient;
    private final KeycloakServiceClientProperties properties;

    private volatile String cachedToken;
    private volatile Instant expiresAt = Instant.EPOCH;

    public String serviceToken() {
        if (isUsable()) {
            return cachedToken;
        }
        return refresh();
    }

    private boolean isUsable() {
        return cachedToken != null && Instant.now().isBefore(expiresAt.minus(SAFETY_MARGIN));
    }

    private synchronized String refresh() {
        if (isUsable()) {
            return cachedToken;
        }

        MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
        form.add("grant_type", "client_credentials");
        form.add("client_id", properties.clientId());
        form.add("client_secret", properties.clientSecret());
        if (properties.scope() != null && !properties.scope().isBlank()) {
            form.add("scope", properties.scope());
        }

        Map<String, Object> response = keycloakWebClient.post()
                .uri(properties.tokenUri())
                .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                .body(BodyInserters.fromFormData(form))
                .retrieve()
                .bodyToMono(new ParameterizedTypeReference<Map<String, Object>>() { })
                .block(properties.timeout() != null ? properties.timeout() : DEFAULT_TIMEOUT);

        if (response == null || !(response.get("access_token") instanceof String token)) {
            throw new IllegalStateException("Keycloak did not return an access token");
        }
        long expiresIn = response.get("expires_in") instanceof Number number ? number.longValue() : 60L;

        this.cachedToken = token;
        this.expiresAt = Instant.now().plusSeconds(expiresIn);
        return token;
    }
}