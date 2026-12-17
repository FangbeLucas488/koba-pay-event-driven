package ci.architectjuniors.kobapay.gateway.configuration;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.web.server.ServerHttpSecurity;
import org.springframework.security.config.annotation.web.reactive.EnableWebFluxSecurity;
import org.springframework.security.web.server.SecurityWebFilterChain;
import org.springframework.security.web.server.context.NoOpServerSecurityContextRepository;
import org.springframework.security.oauth2.server.resource.authentication.ReactiveJwtAuthenticationConverterAdapter;
import org.springframework.web.cors.reactive.CorsConfigurationSource;

import ci.architectjuniors.kobapay.gateway.filter.GatewaySecurityErrorHandler;

/**
 * The gateway is an OAuth2 resource server: a request without a valid Keycloak access token is answered with a 401
 * and never reaches a service.
 *
 * <p>Only authentication is decided here. WHO may do WHAT (role, scope, ownership of a wallet) stays in the services,
 * which validate the token again. The gateway does not rewrite the {@code Authorization: Bearer ...} header: Spring
 * Cloud Gateway forwards it untouched, which is how the identity reaches the services. The {@code TokenRelay}
 * default filter (see {@link TokenRelayConfig}) completes it for OAuth2 login sessions.
 *
 * <p>The chain is stateless: no session, no CSRF (no cookie authentication), no login form.
 */
@Configuration
@EnableWebFluxSecurity
public class SecurityConfig {

    /**
     * Reachable without a token: the Keycloak pass-through routes (login, refresh, logout), the registration, and the
     * probes. Everything else needs a token.
     */
    static final String[] PUBLIC_PATHS = {
            "/identity-service/**",
            "/api/v1/user-wallet-service/auth/register",
            "/actuator/health/**",
            "/actuator/prometheus" };

    @Bean
    SecurityWebFilterChain securityWebFilterChain(ServerHttpSecurity http, GatewaySecurityErrorHandler errors,
                                                  CorsConfigurationSource corsConfigurationSource) {
        return http
                .securityContextRepository(NoOpServerSecurityContextRepository.getInstance())
                .csrf(ServerHttpSecurity.CsrfSpec::disable)
                .httpBasic(ServerHttpSecurity.HttpBasicSpec::disable)
                .formLogin(ServerHttpSecurity.FormLoginSpec::disable)
                .logout(ServerHttpSecurity.LogoutSpec::disable)
                .cors(cors -> cors.configurationSource(corsConfigurationSource))
                .exceptionHandling(handling -> handling
                        .authenticationEntryPoint(errors)
                        .accessDeniedHandler(errors))
                .authorizeExchange(exchanges -> exchanges
                        .pathMatchers(PUBLIC_PATHS).permitAll()
                        .anyExchange().authenticated())
                .oauth2ResourceServer(resourceServer -> resourceServer
                        .authenticationEntryPoint(errors)
                        .accessDeniedHandler(errors)
                        .jwt(jwt -> jwt.jwtAuthenticationConverter(
                                new ReactiveJwtAuthenticationConverterAdapter(
                                        new GatewayJwtAuthenticationConverter()))))
                .build();
    }
}
