package ci.architectjuniors.kobapay.userwallet.user.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.time.Duration;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.reactive.function.client.ClientResponse;
import org.springframework.web.reactive.function.client.ExchangeFunction;
import org.springframework.web.reactive.function.client.WebClient;
import org.springframework.web.reactive.function.client.WebClientRequestException;

import ci.architectjuniors.kobapay.common.exception.DuplicateResourceException;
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
        ExchangeFunction exchange = request -> {
            String path = request.url().getPath();
            if (path.endsWith("/token")) {
                return Mono.just(json(HttpStatus.OK, """
                        {"access_token":"service-token","expires_in":300}
                        """));
            }
            if (request.method() == HttpMethod.POST && path.endsWith("/users")) {
                createRequests.incrementAndGet();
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
                PHONE_NUMBER, "person@example.com", "Secret123", Role.USER, PROVISIONING_ID);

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
    void createUser_keepsConflictAsDuplicateWhenTheKeycloakUserHasAnotherProvisioningId() {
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
            throw new AssertionError("Unexpected Keycloak request: " + request.method() + " " + request.url());
        });

        assertThatThrownBy(() -> client.createUser(user()))
                .isInstanceOf(DuplicateResourceException.class);
    }

    private static NewKeycloakUser user() {
        return new NewKeycloakUser(PHONE_NUMBER, "person@example.com", "Secret123", Role.USER, PROVISIONING_ID);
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
}
