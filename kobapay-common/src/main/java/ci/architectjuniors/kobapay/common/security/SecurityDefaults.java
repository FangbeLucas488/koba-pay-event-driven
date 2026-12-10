package ci.architectjuniors.kobapay.common.security;

import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;

import lombok.AccessLevel;
import lombok.NoArgsConstructor;

/**
 * Security baseline shared by every KobaPay service: stateless, OAuth2 resource server validating the
 * Keycloak access tokens, JSON 401/403. Each service still declares its own route rules after calling
 * {@link #baseline}.
 */
@NoArgsConstructor(access = AccessLevel.PRIVATE)
public final class SecurityDefaults {

    /**
     * Technical endpoints that stay reachable without a token (probes, Prometheus scraping and API docs). The gateway
     * never routes {@code /actuator/**} to the outside, so the metrics are only reachable on the internal network.
     */
    public static final String[] TECHNICAL_PATHS = {
            "/error", "/actuator/health/**", "/actuator/info", "/actuator/prometheus",
            "/v3/api-docs/**", "/swagger-ui/**", "/swagger-ui.html" };

    public static HttpSecurity baseline(HttpSecurity http, KeycloakJwtAuthenticationConverter converter,
            SecurityErrorHandler errors) throws Exception {
        return http
                .csrf(AbstractHttpConfigurer::disable) // Stateless API; no cookie-based authentication.
                .cors(Customizer.withDefaults()) // Reuse the MVC CORS configuration.
                .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .exceptionHandling(e -> e.authenticationEntryPoint(errors).accessDeniedHandler(errors))
                // The JwtDecoder bean (signature, issuer, expiry, audience) is picked up automatically.
                .oauth2ResourceServer(o -> o
                        .jwt(jwt -> jwt.jwtAuthenticationConverter(converter))
                        .authenticationEntryPoint(errors)
                        .accessDeniedHandler(errors));
    }
}
