package ci.architectjuniors.kobapay.userwallet.configuration;

import ci.architectjuniors.kobapay.common.security.KeycloakJwtAuthenticationConverter;
import ci.architectjuniors.kobapay.common.security.SecurityDefaults;
import ci.architectjuniors.kobapay.common.security.SecurityErrorHandler;
import ci.architectjuniors.kobapay.common.security.ServiceTokenProperties;
import ci.architectjuniors.kobapay.common.security.ServiceTokenValidator;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;

/**
 * user-wallet-service is a resource server of Keycloak: it issues no token and holds no key, it only
 * validates the access tokens Keycloak signs (see kobapay-common). Each route is then restricted with
 * {@code @PreAuthorize} on the controllers, by role (USER / ADMIN) or by scope (e.g. {@code wallet:credit}).
 *
 * <p>Registration, login, refresh and logout are public. They sit in their own chain, without any bearer
 * token processing, so a stale or expired token sent along by a client can never turn them into a 401.
 */
@Configuration
@EnableWebSecurity
@EnableMethodSecurity
@EnableConfigurationProperties(ServiceTokenProperties.class)
public class SecurityConfig {

    /**
     * Routes that must work without (or despite) an access token.
     */
    static final String[] PUBLIC_AUTH_PATHS = {
            "/auth/register", "/auth/login", "/auth/refresh", "/auth/logout"};

    @Bean
    @Order(1)
    SecurityFilterChain publicAuthFilterChain(HttpSecurity http) throws Exception {
        return http
                .securityMatcher(PUBLIC_AUTH_PATHS)
                .csrf(AbstractHttpConfigurer::disable) // Stateless API; no cookie-based authentication.
                .cors(Customizer.withDefaults())
                .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(a -> a.anyRequest().permitAll())
                .build();
    }

    @Bean
    @Order(2)
    SecurityFilterChain filterChain(HttpSecurity http, KeycloakJwtAuthenticationConverter converter,
                                    SecurityErrorHandler errors) throws Exception {
        SecurityDefaults.baseline(http, converter, errors)
                .authorizeHttpRequests(a -> a
                        .requestMatchers(SecurityDefaults.TECHNICAL_PATHS).permitAll()
                        .anyRequest().authenticated());
        return http.build();
    }

    /**
     * Validator of the inter-service tokens (transaction-management-service -> user-wallet-service). Its decoder is
     * kept private on purpose: a second {@code JwtDecoder} bean would replace the one that validates user tokens.
     */
    @Bean
    ServiceTokenValidator serviceTokenValidator(ServiceTokenProperties properties) {
        return ServiceTokenValidator.fromProperties(properties);
    }
}
