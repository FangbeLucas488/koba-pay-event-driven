package ci.architectjuniors.kobapay.userwallet.service.user;

import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import org.springframework.stereotype.Component;

import ci.architectjuniors.kobapay.common.security.Role;
import ci.architectjuniors.kobapay.userwallet.model.entity.UserEntity;
import io.github.resilience4j.retry.annotation.Retry;
import io.github.resilience4j.timelimiter.annotation.TimeLimiter;
import jakarta.annotation.PreDestroy;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

/**
 * Retry and time limiter around the WHOLE account creation: Keycloak account, database insert (profile + wallet
 * with the Keycloak id) and sending the KobaPay id back to Keycloak. Settings: {@code resilience4j.retry} and
 * {@code resilience4j.timelimiter}, instance {@value #PROVISIONING}.
 *
 * <p>Every attempt runs {@link TransactionalUserProvisioner#provision} in its own database transaction.
 * Compensation removes a Keycloak account after a failed attempt when possible; the stable provisioning id
 * lets a retry reuse the same Keycloak account if the create request succeeded but its response was lost.
 *
 * <p>{@code @TimeLimiter} only works on a method that returns a {@link CompletableFuture}, so the attempt runs on
 * a virtual thread. When the time is up, the limiter cancels the future and interrupts its worker so the blocking
 * call can abort and run cleanup. The aspect order is Retry(TimeLimiter(method)): each attempt has its own time
 * limit.
 *
 * <p>The annotations only work through the Spring proxy: call this bean from another bean (see
 * {@link UserProvisioner}), never from this class.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class ResilientUserProvisioner {

    /** Name of the retry and time limiter instances in {@code application.yaml}. */
    public static final String PROVISIONING = "user-provisioning";

    private final TransactionalUserProvisioner provisioner;
    private final ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor();

    @Retry(name = PROVISIONING)
    @TimeLimiter(name = PROVISIONING)
    public CompletableFuture<UserEntity> provision(UUID provisioningId, String lastName, String firstName,
                                                   String phoneNumber, String email, String password, Role role) {
        log.info("PROVISIONING attempt started | provisioningId={}", provisioningId);
        CompletableFuture<UserEntity> result = new CompletableFuture<>();
        Future<?> attempt = executor.submit(() -> {
            try {
                result.complete(provisioner.provision(provisioningId, lastName, firstName, phoneNumber, email,
                        password, role));
            } catch (Throwable failure) {
                result.completeExceptionally(failure);
            }
        });
        // Cancelled by the time limiter: interrupt the attempt instead of letting it run on in the background
        result.whenComplete((user, failure) -> {
            if (result.isCancelled()) {
                attempt.cancel(true);
            }
        });
        return result;
    }

    @PreDestroy
    void shutdown() {
        executor.close();
    }
}
