package ci.architectjuniors.kobapay.userwallet.service.user;

import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.TimeoutException;

import org.springframework.stereotype.Component;

import ci.architectjuniors.kobapay.common.exception.DuplicateResourceException;
import ci.architectjuniors.kobapay.common.security.Role;
import ci.architectjuniors.kobapay.userwallet.exception.KeycloakException;
import ci.architectjuniors.kobapay.userwallet.exception.KeycloakUnavailableException;
import ci.architectjuniors.kobapay.userwallet.model.entity.UserEntity;
import lombok.RequiredArgsConstructor;

/**
 * Entry point of the account creation (user creation by an admin, registration, bootstrap admin). It waits for
 * {@link ResilientUserProvisioner}, which retries and time-limits the whole creation, and gives back the
 * exceptions the rest of the service expects.
 */
@Component
@RequiredArgsConstructor
public class UserProvisioner {

    private final ResilientUserProvisioner resilientProvisioner;

    /**
     * @throws DuplicateResourceException   phone number or email already in use
     * @throws KeycloakUnavailableException Keycloak did not answer in time, or kept failing after the retries
     */
    public UserEntity provision(String lastName, String firstName, String phoneNumber, String email,
                                String password, Role role) {
        UUID provisioningId = UUID.randomUUID();
        return await(resilientProvisioner.provision(provisioningId, lastName, firstName, phoneNumber, email,
                password, role));
    }

    /**
     * Business and Keycloak exceptions are rethrown as they are; a time limiter timeout becomes a
     * {@link KeycloakUnavailableException} (HTTP 503).
     */
    private static <T> T await(CompletableFuture<T> future) {
        try {
            return future.join();
        } catch (CompletionException e) {
            Throwable cause = e.getCause();
            if (cause instanceof TimeoutException) {
                throw new KeycloakUnavailableException("The account creation did not complete in time", cause);
            }
            if (cause instanceof RuntimeException runtimeException) {
                throw runtimeException;
            }
            throw new KeycloakException("Unexpected failure during the account creation", cause);
        }
    }
}
