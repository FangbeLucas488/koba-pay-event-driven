package ci.architectjuniors.kobapay.transmngt.configuration;

import ci.architectjuniors.kobapay.common.security.AuthUser;
import ci.architectjuniors.kobapay.common.security.MessageOrigin;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.domain.AuditorAware;
import org.springframework.data.jpa.repository.config.EnableJpaAuditing;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;

import java.util.Optional;

/**
 * Fills {@code @CreatedBy} with the id of the HTTP caller or the RabbitMQ origin user.
 * Kept in its own class (not on the application class) so that web slice tests
 * do not load JPA auditing.
 */
@Configuration
@EnableJpaAuditing
public class JpaAuditingConfiguration {

    /**
     * Empty when there is no human caller or origin header: the column then stays
     * null, which means "created by the system".
     */
    @Bean
    AuditorAware<Long> auditorAware() {
        return () -> Optional.ofNullable(SecurityContextHolder.getContext().getAuthentication())
                .flatMap(authentication -> currentAuditor(authentication));
    }

    private static Optional<Long> currentAuditor(Authentication authentication) {
        if (authentication.getDetails() instanceof MessageOrigin origin) {
            try {
                return Optional.of(Long.parseLong(origin.userId()));
            } catch (NumberFormatException ignored) {
                return Optional.empty();
            }
        }
        if (authentication.getPrincipal() instanceof AuthUser user) {
            return Optional.ofNullable(user.id());
        }
        return Optional.empty();
    }
}
