package ci.architectjuniors.kobapay.common.security;

import java.util.Set;

/**
 * Result of validating an inter-service authentication JWT.
 *
 * <p>Unlike a user token, a service token does not necessarily carry a KobaPay user id
 * (the {@code user_id} claim is {@code null} for a client_credentials grant). The user id that
 * originated the transaction stays in the RabbitMQ command body ({@code WalletMovementCommand.userId}); the
 * JWT proves who sent the command and what it may do, it does not sign the body.
 *
 * @param scopes  granted by Keycloak (e.g. {@code wallet:credit}, {@code wallet:debit}, {@code command:consume})
 */
public record ServiceToken(Set<String> scopes) {

    /** Vérifie qu'un scope est présent dans le token. */
    public boolean hasScope(String scope) {
        return scopes != null && scopes.contains(scope);
    }
}