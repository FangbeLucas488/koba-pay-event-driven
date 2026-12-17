package ci.architectjuniors.kobapay.common.security;

import java.util.Optional;

import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;

import lombok.AccessLevel;
import lombok.NoArgsConstructor;

/**
 * Finds the person on whose behalf the current thread is working, from the {@link SecurityContextHolder}.
 *
 * <ol>
 *   <li>HTTP request: the KobaPay user id of the caller ({@link AuthUser#id()}, from the {@code user_id} claim);</li>
 *   <li>message listener: the user announced by the sender in the {@code X-User-Id} header
 *       ({@link MessageOrigin}, put in the authentication details by {@code BearerTokenPreProcessor}).</li>
 * </ol>
 *
 * Empty when nobody is behind the work (anonymous call, service account without origin user): such an action is
 * considered as done by the system.
 */
@NoArgsConstructor(access = AccessLevel.PRIVATE)
public final class CurrentUser {

    public static Optional<String> id() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication == null) {
            return Optional.empty();
        }
        if (authentication.getDetails() instanceof MessageOrigin origin) {
            return Optional.of(origin.userId());
        }
        if (authentication.getPrincipal() instanceof AuthUser user && user.id() != null) {
            return Optional.of(String.valueOf(user.id()));
        }
        return Optional.empty();
    }
}
