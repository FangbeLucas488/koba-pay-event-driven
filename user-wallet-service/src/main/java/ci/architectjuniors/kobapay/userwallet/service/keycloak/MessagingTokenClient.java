package ci.architectjuniors.kobapay.userwallet.service.keycloak;

import java.time.Instant;
import java.util.Map;

import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.reactive.function.BodyInserters;
import org.springframework.web.reactive.function.client.WebClient;
import org.springframework.web.reactive.function.client.WebClientException;

import ci.architectjuniors.kobapay.userwallet.configuration.properties.ServiceClientProperties;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

/**
 * Obtains and caches the inter-service JWT of user-wallet-service (client_credentials grant). It is attached to
 * every {@code WalletMovementResult} so transaction-management-service can authenticate the sender.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class MessagingTokenClient {

    private static final ParameterizedTypeReference<Map<String, Object>> MAP = new ParameterizedTypeReference<>() {
    };

    private final WebClient webClient;
    private final ServiceClientProperties properties;

    private String cachedToken;
    private Instant cachedTokenExpiry = Instant.EPOCH;

    /** Returns a valid service token, refreshed shortly before it expires. */
    public synchronized String serviceToken() {
        if (cachedToken != null && Instant.now().isBefore(cachedTokenExpiry.minusSeconds(30))) {
            return cachedToken;
        }

        MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
        form.add("grant_type", "client_credentials");
        form.add("client_id", properties.clientId());
        form.add("client_secret", properties.clientSecret());
        if (properties.scope() != null && !properties.scope().isBlank()) {
            form.add("scope", properties.scope());
        }
        try {
            Map<String, Object> body = webClient.post()
                    .uri(properties.tokenUri())
                    .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                    .body(BodyInserters.fromFormData(form))
                    .retrieve()
                    .bodyToMono(MAP)
                    .block();
            if (body == null || !(body.get("access_token") instanceof String token)) {
                throw new IllegalStateException("Keycloak did not return an access_token for the service client");
            }
            long expiresIn = body.get("expires_in") instanceof Number n ? n.longValue() : 60L;
            cachedToken = token;
            cachedTokenExpiry = Instant.now().plusSeconds(expiresIn);
            log.debug("Service token refreshed, expires in {}s", expiresIn);
            return token;
        } catch (WebClientException e) {
            throw new IllegalStateException("Could not obtain the Keycloak service token", e);
        }
    }
}
