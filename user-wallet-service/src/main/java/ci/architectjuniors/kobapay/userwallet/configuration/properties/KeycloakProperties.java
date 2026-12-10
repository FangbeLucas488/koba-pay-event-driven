package ci.architectjuniors.kobapay.userwallet.configuration.properties;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

import org.jspecify.annotations.Nullable;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.validation.annotation.Validated;

import java.time.Duration;

/**
 * How user-wallet-service talks to Keycloak ({@code koba-pay.keycloak.*}).
 *
 * <p>
 * A single confidential client is used: a service account that creates, updates
 * and deletes users (and their
 * role); it can not log anybody in.
 *
 * @param baseUrl           how this service reaches Keycloak (inside Docker:
 *                          {@code http://keycloak:8080})
 * @param realm             name of the realm
 * @param adminClientId     service-account client used to manage users
 * @param adminClientSecret its secret
 * @param timeout           connection and read timeout of every call to
 *                          Keycloak
 */
@Validated
@ConfigurationProperties(prefix = "koba-pay.keycloak")
public record KeycloakProperties(
        @NotBlank String baseUrl,
        @NotBlank @DefaultValue("kobapay") String realm,
        @NotBlank @DefaultValue("user-wallet-service-admin") String adminClientId,
        @NotBlank String adminClientSecret,
        @NotNull @DefaultValue("15s") Duration timeout,
        @NotNull @DefaultValue("5s") Duration connectTimeout) {

    /**
     * Path of the OpenID Connect endpoints of the realm.
     */
    public String openIdPath() {
        return "/realms/" + realm + "/protocol/openid-connect";
    }

    /**
     * Path of the Admin REST API of the realm.
     */
    public String adminPath() {
        return "/admin/realms/" + realm;
    }

    public @Nullable String loginClientSecret() {
        // TODO Auto-generated method stub
        throw new UnsupportedOperationException("Unimplemented method 'loginClientSecret'");
    }
}
