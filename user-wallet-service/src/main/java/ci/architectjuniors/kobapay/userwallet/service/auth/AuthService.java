package ci.architectjuniors.kobapay.userwallet.service.auth;

import ci.architectjuniors.kobapay.userwallet.model.dto.auth.AuthResponse;
import ci.architectjuniors.kobapay.userwallet.model.dto.auth.RegisterRequest;

/**
 * Registration only. Login, refresh and logout are handled by Keycloak, which the front-end reaches through the
 * gateway ({@code /identity-service/token} and {@code /identity-service/logout}).
 */
public interface AuthService {

    /**
     * Creates the account (USER role) and its wallet (0 XOF), registers its
     * credentials in Keycloak, then logs the user in (accessToken + refreshToken).
     *
     * @throws ci.architectjuniors.kobapay.common.exception.DuplicateResourceException phone number or email already in use
     */
    AuthResponse register(RegisterRequest request);
}
