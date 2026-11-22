package ci.architectjuniors.kobapay.gateway.configuration;

import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.validation.annotation.Validated;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

/**
 * How the gateway reaches Keycloak to issue tokens
 * ({@code koba-pay.keycloak.*}).
 *
 * @param baseUrl      how the gateway reaches Keycloak (inside Docker:
 *                     {@code http://keycloak:8080})
 * @param realm        name of the realm
 * @param clientId     confidential client used for the login and refresh grants
 * @param clientSecret secret of that client; it stays on the server and is
 *                     never sent to the browser
 * @param timeout      connection and response timeout of every call to Keycloak
 *                     (a login can be slow while
 *                     Keycloak hashes the password on a busy machine)
 */
@Validated
@ConfigurationProperties(prefix = "koba-pay.keycloak")
public record KeycloakIdentityProperties(
        @NotBlank @DefaultValue("http://localhost:8180") String baseUrl,
        @NotBlank @DefaultValue("kobapay") String realm,
        @NotBlank @DefaultValue("kobapay-auth") String clientId,
        @NotBlank String clientSecret,
        @NotNull @DefaultValue("10s") Duration timeout) {

    /** Path of the OpenID Connect token endpoint of the realm. */
    public String tokenPath() {
        return "/realms/" + realm + "/protocol/openid-connect/token";
    }
}
