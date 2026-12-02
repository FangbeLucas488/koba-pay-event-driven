package ci.architectjuniors.kobapay.common.security;

import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

import jakarta.validation.constraints.NotBlank;

/**
 * Configuration for validating inter-service JWTs ({@code koba-pay.service-token.*}).
 *
 * <p>These tokens are issued by Keycloak via the {@code client_credentials} grant to the emitting service
 * (e.g. {@code transaction-management-service}) and validated by the consuming service (e.g.
 * {@code user-wallet-service}).
 *
 * @param issuer           expected {@code iss} claim, the public address of the Keycloak realm
 * @param jwkSetUri        URL of the realm public keys (used to verify the signature)
 * @param audience         expected {@code aud} claim
 * @param authorizedParty  expected {@code azp} claim: the Keycloak client that obtained the token. Without it, any
 *                         user token that happens to carry the same audience would pass the signature checks
 * @param queueGracePeriod how long after its expiry a token is still accepted. A command can wait in the queue
 *                         while the consumer is down; the token it carries is then older than its lifespan.
 *                         It is also the replay window of a token read from the broker, so keep it as short
 *                         as the longest outage you want to ride out. Defaults to 1 hour
 */
@Validated
@ConfigurationProperties(prefix = "koba-pay.service-token")
public record ServiceTokenProperties(
        @NotBlank String issuer,
        String jwkSetUri,
        @NotBlank String audience,
        @NotBlank String authorizedParty,
        Duration queueGracePeriod
) {

    public ServiceTokenProperties {
        if (queueGracePeriod == null) {
            queueGracePeriod = Duration.ofHours(1);
        }
    }

    /**
     * Same realm and keys, for the tokens obtained by another Keycloak client: the audience and the authorized party
     * are both that client (the convention of the service tokens of this project).
     */
    public ServiceTokenProperties forClient(String clientId) {
        return new ServiceTokenProperties(issuer, jwkSetUri, clientId, clientId, queueGracePeriod);
    }

    /** The configured key URL, or the standard Keycloak URL derived from the issuer. */
    public String resolvedJwkSetUri() {
        if (jwkSetUri != null && !jwkSetUri.isBlank()) {
            return jwkSetUri;
        }
        return (issuer.endsWith("/") ? issuer.substring(0, issuer.length() - 1) : issuer)
                + "/protocol/openid-connect/certs";
    }
}
