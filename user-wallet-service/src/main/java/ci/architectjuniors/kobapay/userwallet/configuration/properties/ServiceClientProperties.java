package ci.architectjuniors.kobapay.userwallet.configuration.properties;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

import jakarta.validation.constraints.NotBlank;

/**
 * Keycloak client used by user-wallet-service to authenticate itself towards transaction-management-service
 * ({@code koba-pay.keycloak.service-client.*}, client_credentials grant).
 *
 * @param tokenUri     Keycloak token endpoint ({@code /realms/{realm}/protocol/openid-connect/token})
 * @param clientId     confidential client id ({@code user-wallet-service})
 * @param clientSecret its secret
 * @param scope requested scopes separated by spaces; optional, when empty Keycloak grants the default scopes of the client
 */
@Validated
@ConfigurationProperties(prefix = "koba-pay.keycloak.service-client")
public record ServiceClientProperties(
        @NotBlank String tokenUri,
        @NotBlank String clientId,
        @NotBlank String clientSecret,
        String scope) {
}
