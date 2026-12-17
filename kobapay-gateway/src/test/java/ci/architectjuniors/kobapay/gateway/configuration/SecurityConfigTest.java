package ci.architectjuniors.kobapay.gateway.configuration;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.reactive.server.SecurityMockServerConfigurers.mockJwt;
import static org.springframework.security.test.web.reactive.server.SecurityMockServerConfigurers.springSecurity;

import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpHeaders;
import org.springframework.security.oauth2.jwt.BadJwtException;
import org.springframework.security.oauth2.jwt.ReactiveJwtDecoder;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;
import org.springframework.test.web.reactive.server.WebTestClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.reactive.CorsConfigurationSource;
import org.springframework.web.cors.reactive.UrlBasedCorsConfigurationSource;
import org.springframework.web.reactive.config.EnableWebFlux;

import ci.architectjuniors.kobapay.gateway.filter.GatewayErrorWriter;
import ci.architectjuniors.kobapay.gateway.filter.GatewaySecurityErrorHandler;
import ci.architectjuniors.kobapay.gateway.filter.CorsPreflightFilter;
import reactor.core.publisher.Mono;
import tools.jackson.databind.json.JsonMapper;

/**
 * What the gateway lets through without a token, and what it refuses. The routes to the services are replaced by a
 * probe controller: only the security chain is under test. {@code mockJwt()} is the reactive counterpart of
 * {@code jwt()}: it authenticates the request without calling the decoder (mocked).
 */
@SpringJUnitConfig({ SecurityConfig.class, SecurityConfigTest.TestBeans.class })
class SecurityConfigTest {

    private static final String PROTECTED_ROUTE = "/api/v1/transaction-management-service/transactions/1";
    private static final String FRONT_ORIGIN = "http://localhost:4200";

    @Autowired
    ApplicationContext context;
    @Autowired
    ReactiveJwtDecoder jwtDecoder;

    WebTestClient client;

    @BeforeEach
    void setUp() {
        client = WebTestClient.bindToApplicationContext(context)
                .apply(springSecurity())
                .configureClient()
                .build();
    }

    @Test
    void requestWithoutToken_returns401WithAJsonBody() {
        client.get().uri(PROTECTED_ROUTE)
                .exchange()
                .expectStatus().isUnauthorized()
                .expectHeader().valueEquals(HttpHeaders.WWW_AUTHENTICATE, "Bearer")
                .expectBody().jsonPath("$.status").isEqualTo(401);
    }

    @Test
    void requestWithForgedToken_returns401() {
        when(jwtDecoder.decode("forged-token")).thenReturn(Mono.error(new BadJwtException("Invalid signature")));

        client.get().uri(PROTECTED_ROUTE)
                .header(HttpHeaders.AUTHORIZATION, "Bearer forged-token")
                .exchange()
                .expectStatus().isUnauthorized();
    }

    @Test
    void requestWithValidToken_reachesTheRoute() {
        client.mutateWith(mockJwt())
                .get().uri(PROTECTED_ROUTE)
                .exchange()
                .expectStatus().isOk();
    }

    @Test
    void loginAndRegistration_needNoToken() {
        client.post().uri("/identity-service/token").exchange().expectStatus().isOk();
        client.post().uri("/api/v1/user-wallet-service/auth/register").exchange().expectStatus().isOk();
    }

    @Test
    void corsPreflight_isAnsweredWithoutToken() {
        client.options().uri(PROTECTED_ROUTE)
                .header(HttpHeaders.ORIGIN, FRONT_ORIGIN)
                .header(HttpHeaders.ACCESS_CONTROL_REQUEST_METHOD, "GET")
                .exchange()
                .expectStatus().isOk()
                .expectHeader().valueEquals(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN, FRONT_ORIGIN);
    }

    @Configuration
    @EnableWebFlux
    static class TestBeans {

        @Bean
        ReactiveJwtDecoder reactiveJwtDecoder() {
            return mock(ReactiveJwtDecoder.class);
        }

        @Bean
        JsonMapper jsonMapper() {
            return JsonMapper.builder().build();
        }

        @Bean
        GatewayErrorWriter gatewayErrorWriter(JsonMapper jsonMapper) {
            return new GatewayErrorWriter(jsonMapper);
        }

        @Bean
        GatewaySecurityErrorHandler gatewaySecurityErrorHandler(GatewayErrorWriter errors) {
            return new GatewaySecurityErrorHandler(errors);
        }

        @Bean
        CorsConfigurationSource corsConfigurationSource() {
            CorsConfiguration configuration = new CorsConfiguration();
            configuration.setAllowedOrigins(List.of(FRONT_ORIGIN));
            configuration.setAllowedMethods(List.of("GET", "POST", "PUT", "PATCH", "DELETE", "OPTIONS"));
            configuration.setAllowedHeaders(List.of("Authorization", "Content-Type", "Accept"));
            UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
            source.registerCorsConfiguration("/**", configuration);
            return source;
        }

        @Bean
        CorsPreflightFilter corsPreflightFilter(CorsConfigurationSource corsConfigurationSource) {
            return new CorsPreflightFilter(corsConfigurationSource);
        }


        @Bean
        ProbeController probeController() {
            return new ProbeController();
        }
    }

    /** Stands for the routes to the services and to Keycloak. */
    @RestController
    static class ProbeController {

        @GetMapping(PROTECTED_ROUTE)
        String protectedRoute() {
            return "ok";
        }

        @PostMapping("/identity-service/token")
        String login() {
            return "ok";
        }

        @PostMapping("/api/v1/user-wallet-service/auth/register")
        String register() {
            return "ok";
        }
    }
}
