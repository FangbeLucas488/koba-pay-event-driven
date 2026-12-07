package ci.architectjuniors.kobapay.userwallet.user.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataIntegrityViolationException;

import ci.architectjuniors.kobapay.common.exception.DuplicateResourceException;
import ci.architectjuniors.kobapay.common.security.Role;
import ci.architectjuniors.kobapay.userwallet.exception.KeycloakException;
import ci.architectjuniors.kobapay.userwallet.model.entity.UserEntity;
import ci.architectjuniors.kobapay.userwallet.repository.UserRepository;
import ci.architectjuniors.kobapay.userwallet.service.keycloak.KeycloakAdminClient;
import ci.architectjuniors.kobapay.userwallet.service.keycloak.NewKeycloakUser;
import ci.architectjuniors.kobapay.userwallet.service.user.TransactionalUserProvisioner;

@ExtendWith(MockitoExtension.class)
class TransactionalUserProvisionerTest {

    private static final UUID PROVISIONING_ID = UUID.fromString("f38e520a-2550-46e7-9e30-87b0a9a34ea1");

    @Mock
    private UserRepository userRepository;
    @Mock
    private KeycloakAdminClient keycloak;

    private TransactionalUserProvisioner provisioner;

    @BeforeEach
    void setUp() {
        provisioner = new TransactionalUserProvisioner(userRepository, keycloak);
    }

    @Test
    void provision_createsKeycloakAccountThenOneProfile_andSendsTheKobaPayIdToKeycloak() {
        when(keycloak.createUser(any(NewKeycloakUser.class))).thenReturn("kc-7");
        when(userRepository.saveAndFlush(any(UserEntity.class))).thenAnswer(call -> {
            UserEntity saved = call.getArgument(0);
            saved.setId(7L);
            return saved;
        });

        UserEntity user = provisioner.provision(PROVISIONING_ID, "Kouassi", "Yoann", "0712345678",
                "Yoann@Mail.CI", "Secret123", Role.USER);

        assertThat(user.getKeycloakId()).isEqualTo("kc-7");
        assertThat(user.getPhoneNumber()).isEqualTo("+2250712345678");
        assertThat(user.getEmail()).isEqualTo("yoann@mail.ci");
        assertThat(user.getWallet()).isNotNull();
        ArgumentCaptor<NewKeycloakUser> sent = ArgumentCaptor.forClass(NewKeycloakUser.class);
        verify(keycloak).createUser(sent.capture());
        assertThat(sent.getValue().role()).isEqualTo(Role.USER);
        assertThat(sent.getValue().provisioningId()).isEqualTo(PROVISIONING_ID);
        assertThat(user.getProvisioningId()).isEqualTo(PROVISIONING_ID);
        // the id only exists after the insert: it is handed to Keycloak afterwards
        // (user_id claim)
        verify(keycloak).updateUser("kc-7", 7L, "+2250712345678", "yoann@mail.ci", PROVISIONING_ID, "Kouassi", "Yoann");
    }

    @Test
    void provision_whenRetryFindsTheAlreadySavedOperation_returnsTheExistingUser() {
        UserEntity existing = UserEntity.builder()
                .id(7L)
                .phoneNumber("+2250712345678")
                .email("yoann@mail.ci")
                .provisioningId(PROVISIONING_ID)
                .build();
        when(userRepository.findByProvisioningId(PROVISIONING_ID)).thenReturn(Optional.of(existing));

        UserEntity user = provisioner.provision(PROVISIONING_ID, "Kouassi", "Yoann", "0712345678",
                "yoann@mail.ci", "Secret123", Role.USER);

        assertThat(user).isSameAs(existing);
        verify(keycloak, never()).createUser(any());
        verify(userRepository, never()).saveAndFlush(any());
    }

    @Test
    void provision_withUsedPhone_createsNothing() {
        when(userRepository.existsByPhoneNumber("+2250712345678")).thenReturn(true);

        assertThatThrownBy(() -> provisioner.provision(PROVISIONING_ID, "Kouassi", "Yoann", "0712345678",
                "y@mail.ci", "Secret123", Role.USER)).isInstanceOf(DuplicateResourceException.class);

        verify(keycloak, never()).createUser(any());
        verify(userRepository, never()).saveAndFlush(any());
    }

    @Test
    void provision_whenKeycloakFails_savesNothing() {
        when(keycloak.createUser(any(NewKeycloakUser.class))).thenThrow(new KeycloakException("down", null));

        assertThatThrownBy(() -> provisioner.provision(PROVISIONING_ID, "Kouassi", "Yoann", "0712345678",
                "y@mail.ci", "Secret123", Role.USER)).isInstanceOf(KeycloakException.class);

        verify(userRepository, never()).saveAndFlush(any());
        verify(keycloak, never()).deleteQuietly(any());
    }

    @Test
    void provision_whenDatabaseFails_removesTheKeycloakAccount() {
        when(keycloak.createUser(any(NewKeycloakUser.class))).thenReturn("kc-9");
        when(userRepository.saveAndFlush(any(UserEntity.class)))
                .thenThrow(new DataIntegrityViolationException("duplicate"));

        assertThatThrownBy(() -> provisioner.provision(PROVISIONING_ID, "Kouassi", "Yoann", "0712345678",
                "y@mail.ci", "Secret123", Role.USER)).isInstanceOf(DuplicateResourceException.class);

        verify(keycloak).deleteQuietly("kc-9");
    }
}
