package ci.architectjuniors.kobapay.transmngt.configuration;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Optional;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;

import ci.architectjuniors.kobapay.common.security.MessageOrigin;

class JpaAuditingConfigurationTest {

    @AfterEach
    void clearSecurityContext() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void usesRabbitMqOriginUserForAuditing() {
        Jwt jwt = Jwt.withTokenValue("service-token").header("alg", "RS256").subject("service").build();
        UsernamePasswordAuthenticationToken authentication =
                new UsernamePasswordAuthenticationToken("service", jwt);
        authentication.setDetails(new MessageOrigin("10"));
        SecurityContextHolder.getContext().setAuthentication(authentication);

        Optional<Long> auditor = new JpaAuditingConfiguration().auditorAware().getCurrentAuditor();

        assertThat(auditor).contains(10L);
    }

    @Test
    void rejectsInvalidRabbitMqOriginUserForAuditing() {
        Jwt jwt = Jwt.withTokenValue("service-token").header("alg", "RS256").subject("service").build();
        UsernamePasswordAuthenticationToken authentication =
                new UsernamePasswordAuthenticationToken("service", jwt);
        authentication.setDetails(new MessageOrigin("10"));
        SecurityContextHolder.getContext().setAuthentication(authentication);
        authentication.setDetails(new Object());

        Optional<Long> auditor = new JpaAuditingConfiguration().auditorAware().getCurrentAuditor();

        assertThat(auditor).isEmpty();
    }
}
