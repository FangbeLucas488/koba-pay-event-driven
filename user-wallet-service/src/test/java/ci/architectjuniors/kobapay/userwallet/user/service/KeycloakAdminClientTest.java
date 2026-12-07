package ci.architectjuniors.kobapay.userwallet.user.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.net.URI;
import java.time.Duration;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.Test;
import org.springframework.http.codec.HttpMessageWriter;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.client.reactive.ClientHttpRequest;
import org.springframework.http.server.reactive.ServerHttpRequest;
import org.springframework.mock.http.client.reactive.MockClientHttpRequest;
import org.springframework.web.reactive.function.BodyInserter;
import org.springframework.web.reactive.function.client.ExchangeStrategies;
import org.springframework.web.reactive.function.client.ClientResponse;
import org.springframework.web.reactive.function.client.ExchangeFunction;
import org.springframework.web.reactive.function.client.WebClient;
import org.springframework.web.reactive.function.client.WebClientRequestException;

import ci.architectjuniors.kobapay.common.security.Role;
import ci.architectjuniors.kobapay.userwallet.configuration.properties.KeycloakProperties;
import ci.architectjuniors.kobapay.userwallet.exception.KeycloakException;
import ci.architectjuniors.kobapay.userwallet.exception.KeycloakUnavailableException;
import ci.architectjuniors.kobapay.userwallet.service.keycloak.KeycloakAdminClient;
import ci.architectjuniors.kobapay.userwallet.service.keycloak.NewKeycloakUser;
import reactor.core.publisher.Mono;

class KeycloakAdminClientTest {

    private static final UUID PROVISIONING_ID = UUID.fromString("f38e520a-2550-46e7-9e30-87b0a9a34ea1");
    private static final String PHONE_NUMBER = "+2250701020304";

    @Test
    void createUser_recoversTheKeycloakIdWhenTheCreateResponseIsLost() {
        AtomicInteger createRequests = new AtomicInteger();
        AtomicReference<String> createBody = new AtomicReference<>();
        ExchangeFunction exchange = request -> {
            String path = request.url().getPath();
            if (path.endsWith("/token")) {
                return Mono.just(json(HttpStatus.OK, """
                        {"access_token":"service-token","expires_in":300}
                        """));
            }
            if (request.method() == HttpMethod.POST && path.endsWith("/users")) {
                createRequests.incrementAndGet();
                createBody.set(bodyAsString(request.body(), request.method(), request.url()));
                return Mono.error(new WebClientRequestException(new IOException("response lost"),
                        request.method(), request.url(), request.headers()));
            }
            if (request.method() == HttpMethod.GET && path.endsWith("/users")) {
                return Mono.just(json(HttpStatus.OK, """
                        [{
                          "id":"kc-user-7",
                          "username":"%s",
                          "attributes":{"provisioning_id":["%s"]}
                        }]
                        """.formatted(PHONE_NUMBER, PROVISIONING_ID)));
            }
            if (request.method() == HttpMethod.GET && path.endsWith("/roles/USER")) {
                return Mono.just(json(HttpStatus.OK, """
                        {"id":"role-user","name":"USER"}
                        """));
            }
            if (request.method() == HttpMethod.POST && path.endsWith("/role-mappings/realm")) {
                return Mono.just(ClientResponse.create(HttpStatus.NO_CONTENT).build());
            }
            throw new AssertionError("Unexpected Keycloak request: " + request.method() + " " + request.url());
        };

        KeycloakAdminClient client = client(exchange);
        NewKeycloakUser user = new NewKeycloakUser(
                PHONE_NUMBER, "person@example.com", "Secret123", Role.USER, PROVISIONING_ID, "first", "last");

        String keycloakId = client.createUser(user);

        assertThat(keycloakId).isEqualTo("kc-user-7");
        assertThat(createRequests).hasValue(1);
    }

    @Test
    void createUser_retriesOnlyConfiguredTransientStatuses() {
        for (HttpStatus status : new HttpStatus[] {
                HttpStatus.TOO_MANY_REQUESTS,
                HttpStatus.INTERNAL_SERVER_ERROR,
                HttpStatus.BAD_GATEWAY,
                HttpStatus.SERVICE_UNAVAILABLE,
                HttpStatus.GATEWAY_TIMEOUT
        }) {
            KeycloakAdminClient client = client(request -> {
                String path = request.url().getPath();
                if (path.endsWith("/token")) {
                    return Mono.just(json(HttpStatus.OK, """
                            {"access_token":"service-token","expires_in":300}
                            """));
                }
                if (request.method() == HttpMethod.POST && path.endsWith("/users")) {
                    return Mono.just(json(status, "{}"));
                }
                if (request.method() == HttpMethod.GET && path.endsWith("/users")) {
                    return Mono.just(json(HttpStatus.OK, "[]"));
                }
                throw new AssertionError("Unexpected Keycloak request: " + request.method() + " " + request.url());
            });

            assertThatThrownBy(() -> client.createUser(user()))
                    .as("HTTP %s should be classified as temporary", status.value())
                    .isInstanceOf(KeycloakUnavailableException.class);
        }
    }

    @Test
    void createUser_doesNotRetryBusinessStatuses() {
        for (HttpStatus status : new HttpStatus[] {
                HttpStatus.BAD_REQUEST,
                HttpStatus.UNAUTHORIZED,
                HttpStatus.FORBIDDEN,
                HttpStatus.NOT_FOUND
        }) {
            AtomicInteger lookups = new AtomicInteger();
            KeycloakAdminClient client = client(request -> {
                String path = request.url().getPath();
                if (path.endsWith("/token")) {
                    return Mono.just(json(HttpStatus.OK, """
                            {"access_token":"service-token","expires_in":300}
                            """));
                }
                if (request.method() == HttpMethod.POST && path.endsWith("/users")) {
                    return Mono.just(json(status, "{}"));
                }
                if (request.method() == HttpMethod.GET && path.endsWith("/users")) {
                    lookups.incrementAndGet();
                    return Mono.just(json(HttpStatus.OK, "[]"));
                }
                throw new AssertionError("Unexpected Keycloak request: " + request.method() + " " + request.url());
            });

            assertThatThrownBy(() -> client.createUser(user()))
                    .as("HTTP %s should remain a non-retryable Keycloak error", status.value())
                    .isInstanceOf(KeycloakException.class)
                    .isNotInstanceOf(KeycloakUnavailableException.class);
            assertThat(lookups).hasValue(0);
        }
    }

    @Test
    void createUser_adoptsAnOrphanKeycloakUserLeftByAnotherProvisioningId() {
        AtomicInteger passwordResets = new AtomicInteger();
        KeycloakAdminClient client = client(request -> {
            String path = request.url().getPath();
            if (path.endsWith("/token")) {
                return Mono.just(json(HttpStatus.OK, """
                        {"access_token":"service-token","expires_in":300}
                        """));
            }
            if (request.method() == HttpMethod.POST && path.endsWith("/users")) {
                return Mono.just(json(HttpStatus.CONFLICT, "{}"));
            }
            if (request.method() == HttpMethod.GET && path.endsWith("/users")) {
                return Mono.just(json(HttpStatus.OK, """
                        [{
                          "id":"kc-user-existing",
                          "username":"%s",
                          "attributes":{"provisioning_id":["another-operation"]}
                        }]
                        """.formatted(PHONE_NUMBER)));
            }
            if (request.method() == HttpMethod.PUT && path.endsWith("/reset-password")) {
                passwordResets.incrementAndGet();
                return Mono.just(ClientResponse.create(HttpStatus.NO_CONTENT).build());
            }
            if (request.method() == HttpMethod.GET && path.endsWith("/role-mappings/realm")) {
                return Mono.just(json(HttpStatus.OK, "[]"));
            }
            if (request.method() == HttpMethod.GET && path.endsWith("/roles/USER")) {
                return Mono.just(json(HttpStatus.OK, """
                        {"id":"role-user","name":"USER"}
                        """));
            }
            if (request.method() == HttpMethod.POST && path.endsWith("/role-mappings/realm")) {
                return Mono.just(ClientResponse.create(HttpStatus.NO_CONTENT).build());
            }
            throw new AssertionError("Unexpected Keycloak request: " + request.method() + " " + request.url());
        });

        assertThat(client.createUser(user())).isEqualTo("kc-user-existing");
        assertThat(passwordResets).hasValue(1);
    }

    private static NewKeycloakUser user() {
        return new NewKeycloakUser(PHONE_NUMBER, "person@example.com", "Secret123", Role.USER, PROVISIONING_ID,
                "first", "last");
    }

    private static KeycloakAdminClient client(ExchangeFunction exchange) {
        WebClient webClient = WebClient.builder()
                .baseUrl("http://keycloak.test")
                .exchangeFunction(exchange)
                .build();
        KeycloakProperties properties = new KeycloakProperties(
                "http://keycloak.test", "kobapay", "login-client", "login-secret",
                "admin-client", "admin-secret", Duration.ofSeconds(3));
        return new KeycloakAdminClient(webClient, properties);
    }

    private static ClientResponse json(HttpStatus status, String body) {
        return ClientResponse.create(status)
                .header(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_JSON_VALUE)
                .body(body)
                .build();
    }

    private static String bodyAsString(
            BodyInserter<?, ? super ClientHttpRequest> body, HttpMethod method, URI uri) {
        MockClientHttpRequest request = new MockClientHttpRequest(method, uri);
        ExchangeStrategies strategies = ExchangeStrategies.withDefaults();
        BodyInserter.Context context = new BodyInserter.Context() {
            @Override
            public java.util.List<HttpMessageWriter<?>> messageWriters() {
                return strategies.messageWriters();
            }

            @Override
            public Optional<ServerHttpRequest> serverRequest() {
                return Optional.empty();
            }

            @Override
            public Map<String, Object> hints() {
                return Map.of();
            }
        };
        body.insert(request, context).block();
        return request.getBodyAsString().block();
    }
}
