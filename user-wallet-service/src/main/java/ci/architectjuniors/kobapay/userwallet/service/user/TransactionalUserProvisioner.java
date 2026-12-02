package ci.architectjuniors.kobapay.userwallet.service.user;

import java.util.UUID;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import ci.architectjuniors.kobapay.common.exception.DuplicateResourceException;
import ci.architectjuniors.kobapay.common.security.Role;
import ci.architectjuniors.kobapay.userwallet.model.entity.UserEntity;
import ci.architectjuniors.kobapay.userwallet.model.entity.WalletEntity;
import ci.architectjuniors.kobapay.userwallet.repository.UserRepository;
import ci.architectjuniors.kobapay.userwallet.service.keycloak.KeycloakAdminClient;
import ci.architectjuniors.kobapay.userwallet.service.keycloak.NewKeycloakUser;
import ci.architectjuniors.kobapay.userwallet.utils.Identifiers;
import lombok.RequiredArgsConstructor;

/**
 * One attempt to create an account, in one database transaction. Retry and time
 * limit are NOT handled here:
 * see {@link ResilientUserProvisioner}, which runs this class once per attempt,
 * and {@link UserProvisioner},
 * the entry point used by the rest of the service.
 *
 * <p>Creates the Keycloak account first, then the KobaPay profile and wallet in the database, and finally sends
 * the generated KobaPay id to Keycloak for use in tokens. If a later step fails, the database transaction is
 * rolled back and the Keycloak account is removed when possible.
 */
@Component
@RequiredArgsConstructor
public class TransactionalUserProvisioner {

    private static final String PHONE_TAKEN = "Ce numéro de téléphone est déjà utilisé";
    private static final String EMAIL_TAKEN = "Cet email est déjà utilisé";

    private final UserRepository userRepository;
    private final KeycloakAdminClient keycloak;

    /** @throws DuplicateResourceException phone number or email already in use */
    @Transactional
    public UserEntity provision(UUID provisioningId, String lastName, String firstName, String phoneNumber,
            String email, String password, Role role) {
        String phone = Identifiers.normalizePhone(phoneNumber);
        String mail = Identifiers.normalizeEmail(email);
        UserEntity existing = userRepository.findByProvisioningId(provisioningId).orElse(null);
        if (existing != null) {
            if (!phone.equals(existing.getPhoneNumber()) || !mail.equals(existing.getEmail())) {
                throw new DuplicateResourceException("Provisioning id is already associated with another user");
            }
            return existing;
        }
        if (userRepository.existsByPhoneNumber(phone)) {
            throw new DuplicateResourceException(PHONE_TAKEN);
        }
        if (userRepository.existsByEmail(mail)) {
            throw new DuplicateResourceException(EMAIL_TAKEN);
        }

        // Nothing to clean up if this fails: the account was not created.
        String keycloakId = keycloak.createUser(new NewKeycloakUser(phone, mail, password, role, provisioningId));
        try {
            UserEntity user = UserEntity.builder()
                    .lastName(lastName.trim())
                    .firstName(firstName.trim())
                    .phoneNumber(phone)
                    .email(mail)
                    .role(role)
                    .keycloakId(keycloakId)
                    .provisioningId(provisioningId)
                    .build();
            user.attachWallet(new WalletEntity());

            UserEntity saved = userRepository.saveAndFlush(user); // the only database write
            keycloak.updateUser(keycloakId, saved.getId(), phone, mail, provisioningId);
            return saved;
        } catch (DataIntegrityViolationException e) { // concurrent registration: a unique constraint caught it
            cleanUpKeycloak(keycloakId);
            throw new DuplicateResourceException("Téléphone ou email déjà utilisé");
        } catch (RuntimeException e) {
            cleanUpKeycloak(keycloakId);
            throw e;
        }
    }

    /**
     * Removes the Keycloak account created by a failed attempt. When the time
     * limiter cancels the attempt, its
     * thread is interrupted: the flag is cleared during the cleanup (otherwise the
     * HTTP call would be aborted at
     * once and the account would stay in Keycloak) then set again.
     */
    private void cleanUpKeycloak(String keycloakId) {
        boolean interrupted = Thread.interrupted();
        try {
            keycloak.deleteQuietly(keycloakId);
        } finally {
            if (interrupted) {
                Thread.currentThread().interrupt();
            }
        }
    }
}
