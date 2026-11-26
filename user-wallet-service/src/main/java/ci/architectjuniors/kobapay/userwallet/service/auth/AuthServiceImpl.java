package ci.architectjuniors.kobapay.userwallet.service.auth;

import org.springframework.stereotype.Service;

import ci.architectjuniors.kobapay.common.security.Role;
import ci.architectjuniors.kobapay.userwallet.model.dto.auth.AuthResponse;
import ci.architectjuniors.kobapay.userwallet.model.dto.auth.RegisterRequest;
import ci.architectjuniors.kobapay.userwallet.model.entity.UserEntity;
import ci.architectjuniors.kobapay.userwallet.model.mapper.UserMapper;
import ci.architectjuniors.kobapay.userwallet.service.keycloak.KeycloakTokenClient;
import ci.architectjuniors.kobapay.userwallet.service.keycloak.KeycloakTokens;
import ci.architectjuniors.kobapay.userwallet.service.user.UserProvisioner;
import lombok.RequiredArgsConstructor;

/**
 * Registration. Keycloak owns the credentials and the sessions: after the account is created, the new user is
 * signed in once so that the front-end gets its first tokens in the registration answer.
 */
@Service
@RequiredArgsConstructor
public class AuthServiceImpl implements AuthService {

    private final UserProvisioner provisioner;
    private final KeycloakTokenClient keycloakTokens;
    private final UserMapper mapper;

    /**
     * Creates a USER account (profile, wallet at 0 XOF, Keycloak credentials) then logs it in.
     */
    @Override
    public AuthResponse register(RegisterRequest request) {
        UserEntity user = provisioner.provision(request.lastName(), request.firstName(), request.phoneNumber(),
                request.email(), request.password(), Role.USER); // the role is never provided by the client
        KeycloakTokens tokens = keycloakTokens.login(user.getPhoneNumber(), request.password());
        return new AuthResponse(tokens.accessToken(), "Bearer", tokens.expiresIn(), mapper.toResponse(user),
                tokens.refreshToken());
    }
}
