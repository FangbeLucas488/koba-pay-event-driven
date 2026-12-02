package ci.architectjuniors.kobapay.gateway.routing;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

import java.time.Duration;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.cloud.client.discovery.ReactiveDiscoveryClient;
import org.springframework.cloud.gateway.filter.FilterDefinition;

import ci.architectjuniors.kobapay.gateway.configuration.GatewayProperties;
import reactor.core.publisher.Flux;

class ServiceIdRouteDefinitionLocatorTest {

    @Test
    void routesConfigureRetryAndCircuitBreakerForTemporaryFailuresOnly() {
        ReactiveDiscoveryClient discoveryClient = org.mockito.Mockito.mock(ReactiveDiscoveryClient.class);
        when(discoveryClient.getServices()).thenReturn(Flux.just("user-wallet-service"));

        GatewayProperties properties = new GatewayProperties(
                List.of("http://localhost:4200"),
                new GatewayProperties.Resilience(
                        new GatewayProperties.Retry(
                                2,
                                List.of("GET"),
                                List.of("TOO_MANY_REQUESTS", "INTERNAL_SERVER_ERROR", "BAD_GATEWAY",
                                        "SERVICE_UNAVAILABLE", "GATEWAY_TIMEOUT"),
                                List.of("java.io.IOException", "java.util.concurrent.TimeoutException"),
                                Duration.ofMillis(300),
                                Duration.ofMillis(600),
                                2),
                        new GatewayProperties.CircuitBreaker(
                                20,
                                10,
                                50,
                                Duration.ofSeconds(15),
                                5,
                                List.of("INTERNAL_SERVER_ERROR", "BAD_GATEWAY", "SERVICE_UNAVAILABLE",
                                        "GATEWAY_TIMEOUT")),
                        new GatewayProperties.TimeLimiter(Duration.ofSeconds(40))));

        ServiceIdRouteDefinitionLocator locator = new ServiceIdRouteDefinitionLocator(discoveryClient, properties);
        List<FilterDefinition> filters = locator.getRouteDefinitions().blockFirst().getFilters();
        Map<String, String> retry = filters.stream()
                .filter(filter -> filter.getName().equals("Retry"))
                .findFirst()
                .orElseThrow()
                .getArgs();
        Map<String, String> circuitBreaker = filters.stream()
                .filter(filter -> filter.getName().equals("CircuitBreaker"))
                .findFirst()
                .orElseThrow()
                .getArgs();

        assertThat(retry)
                .containsEntry("retries", "2")
                .containsEntry("methods", "GET")
                .containsEntry("statuses",
                        "TOO_MANY_REQUESTS,INTERNAL_SERVER_ERROR,BAD_GATEWAY,SERVICE_UNAVAILABLE,GATEWAY_TIMEOUT")
                .containsEntry("exceptions", "java.io.IOException,java.util.concurrent.TimeoutException")
                .containsEntry("backoff.firstBackoff", "300ms")
                .containsEntry("backoff.maxBackoff", "600ms")
                .containsEntry("backoff.factor", "2");
        assertThat(circuitBreaker.get("statusCodes"))
                .isEqualTo("INTERNAL_SERVER_ERROR,BAD_GATEWAY,SERVICE_UNAVAILABLE,GATEWAY_TIMEOUT");
    }
}
