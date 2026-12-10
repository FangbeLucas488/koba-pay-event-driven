package ci.architectjuniors.kobapay.userwallet.service.auth;

import org.springframework.stereotype.Service;

import ci.architectjuniors.kobapay.common.security.Role;
import ci.architectjuniors.kobapay.userwallet.model.dto.auth.RegisterRequest;
import ci.architectjuniors.kobapay.userwallet.model.dto.user.UserResponse;
import ci.architectjuniors.kobapay.userwallet.model.entity.UserEntity;
import ci.architectjuniors.kobapay.userwallet.model.mapper.UserMapper;
import ci.architectjuniors.kobapay.userwallet.service.user.UserProvisioner;
import lombok.RequiredArgsConstructor;

/**
 * Registration. Keycloak owns the credentials and the sessions: this service only creates the account. The front-end
 * then signs in with its own client (kobapay-web), so that it can refresh the tokens it receives.
 */
@Service
@RequiredArgsConstructor
public class AuthServiceImpl implements AuthService {

    private final UserProvisioner provisioner;
    private final UserMapper mapper;

    /**
     * Creates a USER account (profile, wallet at 0 XOF, Keycloak credentials).
     */
    @Override
    public UserResponse register(RegisterRequest request) {
        UserEntity user = provisioner.provision(request.lastName(), request.firstName(), request.phoneNumber(),
                request.email(), request.password(), Role.USER); // the role is never provided by the client
        return mapper.toResponse(user);
    }
}
