package ci.architectjuniors.kobapay.common.configuration;
import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

import jakarta.validation.constraints.NotBlank;

/**
 * How this service authenticates itself against Keycloak (client_credentials grant).
 */
@Validated
@ConfigurationProperties(prefix = "koba-pay.keycloak.service-client")
public record KeycloakServiceClientProperties(
        @NotBlank String tokenUri,
        @NotBlank String clientId,
        @NotBlank String clientSecret,
        String scope,
        Duration timeout) {
}