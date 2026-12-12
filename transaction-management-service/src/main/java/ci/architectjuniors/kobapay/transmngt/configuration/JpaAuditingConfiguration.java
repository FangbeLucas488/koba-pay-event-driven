package ci.architectjuniors.kobapay.transmngt.configuration;

import ci.architectjuniors.kobapay.common.security.AuthUser;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.domain.AuditorAware;
import org.springframework.data.jpa.repository.config.EnableJpaAuditing;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;

import java.util.Optional;

/**
 * Fills {@code @CreatedBy} with the id of the user who made the HTTP call.
 * Kept in its own class (not on the application class) so that web slice tests
 * do not load JPA auditing.
 */
@Configuration
@EnableJpaAuditing
public class JpaAuditingConfiguration {

    /**
     * Empty when there is no human caller (message listener thread, service
     * account): the column then stays
     * null, which means "created by the system".
     */
    @Bean
    AuditorAware<Long> auditorAware() {
        return () -> Optional.ofNullable(SecurityContextHolder.getContext().getAuthentication())
                .map(Authentication::getPrincipal)
                .filter(AuthUser.class::isInstance)
                .map(AuthUser.class::cast)
                .map(AuthUser::id);
    }
}
