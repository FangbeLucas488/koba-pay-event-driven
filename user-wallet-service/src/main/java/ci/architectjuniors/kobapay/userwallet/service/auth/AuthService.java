package ci.architectjuniors.kobapay.userwallet.service.auth;

import ci.architectjuniors.kobapay.userwallet.model.dto.auth.RegisterRequest;
import ci.architectjuniors.kobapay.userwallet.model.dto.user.UserResponse;

/**
 * Registration only. Login, refresh and logout are handled by Keycloak, which the front-end reaches through the
 * gateway ({@code /identity-service/token} and {@code /identity-service/logout}).
 */
public interface AuthService {

    /**
     * Creates the account (USER role) and its wallet (0 XOF), registers its
     * credentials in Keycloak. No token is issued: the client signs in against Keycloak itself.
     *
     * @throws ci.architectjuniors.kobapay.common.exception.DuplicateResourceException phone number or email already in use
     */
    UserResponse register(RegisterRequest request);
}
