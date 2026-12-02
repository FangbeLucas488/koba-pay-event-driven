package ci.architectjuniors.kobapay.userwallet.service.user;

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

/**
 * Retry and time limiter around the WHOLE account creation: Keycloak account, database insert (profile + wallet
 * with the Keycloak id) and sending the KobaPay id back to Keycloak. Settings: {@code resilience4j.retry} and
 * {@code resilience4j.timelimiter}, instance {@value #PROVISIONING}.
 *
 * <p>Every attempt runs {@link TransactionalUserProvisioner#provision} in its own transaction, which either
 * completes entirely or is undone (database rollback + Keycloak account deleted). A retry therefore always
 * starts from a clean state: if one of the two places fails, nothing stays in the other.
 *
 * <p>{@code @TimeLimiter} only works on a method that returns a {@link CompletableFuture}, so the attempt runs on
 * a virtual thread. When the time is up, the limiter cancels the future and the thread of the attempt is
 * interrupted, so that it stops and cleans up. The aspect order is Retry(TimeLimiter(method)): each attempt has
 * its own time limit.
 *
 * <p>The annotations only work through the Spring proxy: call this bean from another bean (see
 * {@link UserProvisioner}), never from this class.
 */
@Component
@RequiredArgsConstructor
public class ResilientUserProvisioner {

    /** Name of the retry and time limiter instances in {@code application.yaml}. */
    public static final String PROVISIONING = "user-provisioning";

    private final TransactionalUserProvisioner provisioner;
    private final ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor();

    @Retry(name = PROVISIONING)
    @TimeLimiter(name = PROVISIONING)
    public CompletableFuture<UserEntity> provision(String lastName, String firstName, String phoneNumber,
                                                   String email, String password, Role role) {
        CompletableFuture<UserEntity> result = new CompletableFuture<>();
        Future<?> attempt = executor.submit(() -> {
            try {
                result.complete(provisioner.provision(lastName, firstName, phoneNumber, email, password, role));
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
