package ci.architectjuniors.kobapay.userwallet.auth.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import ci.architectjuniors.kobapay.common.security.Role;
import ci.architectjuniors.kobapay.userwallet.model.dto.auth.AuthResponse;
import ci.architectjuniors.kobapay.userwallet.model.dto.auth.RegisterRequest;
import ci.architectjuniors.kobapay.userwallet.model.entity.UserEntity;
import ci.architectjuniors.kobapay.userwallet.model.mapper.UserMapper;
import ci.architectjuniors.kobapay.userwallet.service.auth.AuthServiceImpl;
import ci.architectjuniors.kobapay.userwallet.service.keycloak.KeycloakTokenClient;
import ci.architectjuniors.kobapay.userwallet.service.keycloak.KeycloakTokens;
import ci.architectjuniors.kobapay.userwallet.service.user.UserProvisioner;

@ExtendWith(MockitoExtension.class)
class AuthServiceImplTest {

        @Mock
        private UserProvisioner provisioner;
        @Mock
        private KeycloakTokenClient keycloakTokens;
        @Mock
        private UserMapper mapper;
        @InjectMocks
        private AuthServiceImpl authService;

        @Test
        void register_usesTheSameProvisioningIdAndLogsInTheProvisionedUser() {
                RegisterRequest request = new RegisterRequest(
                                "Kouassi", "Yoann", "0712345678", "y@mail.ci", "Secret123");
                UserEntity user = UserEntity.builder().phoneNumber("+2250712345678").build();
                KeycloakTokens tokens = new KeycloakTokens("access", "refresh", 3600);
                when(provisioner.provision(request.lastName(), request.firstName(), request.phoneNumber(),
                                request.email(), request.password(), Role.USER)).thenReturn(user);
                when(keycloakTokens.login(user.getPhoneNumber(), request.password())).thenReturn(tokens);

                AuthResponse response = authService.register(request);

                assertThat(response.accessToken()).isEqualTo("access");
                assertThat(response.refreshToken()).isEqualTo("refresh");
                verify(provisioner).provision(request.lastName(), request.firstName(), request.phoneNumber(),
                                request.email(), request.password(), Role.USER);
                verify(keycloakTokens).login(user.getPhoneNumber(), request.password());
        }
}
