package ci.architectjuniors.kobapay.gateway.configuration;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

import jakarta.validation.constraints.NotBlank;

/**
 * How the gateway validates the Keycloak access tokens ({@code koba-pay.gateway.security.*}).
 *
 * <p>No audience is checked here: a user token is meant for several services, each of them checks that its own name
 * is in the {@code aud} claim.
 *
 * @param issuer     expected {@code iss} claim: the PUBLIC address of the realm (the one the browser used)
 * @param jwkSetUri  where the realm public keys are downloaded, from the address this service really uses to reach
 *                   Keycloak (inside Docker: {@code keycloak:8080}); it can differ from the issuer
 */
@Validated
@ConfigurationProperties(prefix = "koba-pay.gateway.security")
public record GatewaySecurityProperties(
        @NotBlank String issuer,
        @NotBlank String jwkSetUri) {
}
