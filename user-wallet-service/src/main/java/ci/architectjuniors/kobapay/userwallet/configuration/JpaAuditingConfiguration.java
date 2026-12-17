package ci.architectjuniors.kobapay.userwallet.configuration;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.domain.AuditorAware;
import org.springframework.data.jpa.repository.config.EnableJpaAuditing;

import ci.architectjuniors.kobapay.common.security.CurrentUser;

/**
 * Fills {@code @CreatedBy} and {@code @LastModifiedBy} with the id of the user behind the current work: the HTTP
 * caller, or, in a message listener, the user announced in the {@code X-User-Id} header of the message.
 * Kept in its own class (not on the application class) so that web slice tests do not load JPA auditing.
 */
@Configuration
@EnableJpaAuditing
public class JpaAuditingConfiguration {

    /**
     * Empty when nobody is behind the work (anonymous call, message without origin user): the column then stays
     * null, which means "done by the system".
     */
    @Bean
    AuditorAware<String> auditorAware() {
        return CurrentUser::id;
    }
}
