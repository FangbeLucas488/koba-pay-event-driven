package ci.architectjuniors.kobapay.gateway.routing;

import java.net.URI;
import java.util.List;
import java.util.Locale;

import org.springframework.cloud.client.discovery.ReactiveDiscoveryClient;
import org.springframework.cloud.gateway.filter.FilterDefinition;
import org.springframework.cloud.gateway.handler.predicate.PredicateDefinition;
import org.springframework.cloud.gateway.route.RouteDefinition;
import org.springframework.cloud.gateway.route.RouteDefinitionLocator;
import org.springframework.stereotype.Component;

import ci.architectjuniors.kobapay.gateway.configuration.GatewayProperties;
import ci.architectjuniors.kobapay.gateway.filter.FallbackController;
import lombok.RequiredArgsConstructor;
import reactor.core.publisher.Flux;

/**
 * Builds the gateway routes from the Eureka registry, using the service id as the path prefix.
 *
 * <p>For every registered service, a route {@code Path=/<service-id>/**} to {@code lb://<service-id>} is created,
 * and the prefix is stripped before the request is forwarded. Example:
 * {@code /user-wallet-service/api/v1/auth/login} is sent to {@code user-wallet-service} as
 * {@code /api/v1/auth/login}. Two services can therefore expose the same endpoint without any conflict.
 *
 * <p>Every route is protected by the same filters, in this order (the first one is the outermost):
 * <ol>
 *   <li>{@code StripPrefix}: removes the {@code /api/v1/<service-id>} prefix;</li>
 *   <li>{@code CircuitBreaker}: one breaker per service, with a time limiter that bounds the whole request
 *       (retries included) and a fallback answer when the service is unreachable, too slow or its circuit is
 *       open;</li>
 *   <li>{@code Retry}: replays idempotent GET requests that failed because of a connection problem, timeout,
 *       429 or selected 5xx responses, with an exponential pause.</li>
 * </ol>
 *
 * <p>The routes are rebuilt each time the registry changes, so a service that starts or stops is taken into
 * account without restarting the gateway.
 */

@Component
@RequiredArgsConstructor
public class ServiceIdRouteDefinitionLocator implements RouteDefinitionLocator {

    // Public API version, owned by the gateway only
    private static final String API_PREFIX = "/api/v1";
    // Segments to remove before forwarding: "api", "v1" and the service id
    private static final int SEGMENTS_TO_STRIP = 3;

    private final ReactiveDiscoveryClient discoveryClient;
    private final GatewayProperties properties;

    @Override
    public Flux<RouteDefinition> getRouteDefinitions() {
        return discoveryClient.getServices().map(this::toRouteDefinition);
    }

    private RouteDefinition toRouteDefinition(String serviceId) {
        String prefix = API_PREFIX + "/" + serviceId.toLowerCase(Locale.ROOT);

        RouteDefinition route = new RouteDefinition();
        route.setId(serviceId);
        route.setUri(URI.create("lb://" + serviceId));
        route.setPredicates(List.of(new PredicateDefinition("Path=" + prefix + "/**")));
        route.setFilters(List.of(
                new FilterDefinition("StripPrefix=" + SEGMENTS_TO_STRIP),
                circuitBreakerFilter(serviceId),
                retryFilter(),
                new FilterDefinition("AttemptLog"))); // after Retry: one log line per attempt
        return route;
    }

    /**
     * Circuit breaker named after the service, so each service has its own circuit. Its time limiter and
     * thresholds come from {@code ResilienceConfig}; selected server errors also count as failures.
     */
    private FilterDefinition circuitBreakerFilter(String serviceId) {
        FilterDefinition filter = new FilterDefinition();
        filter.setName("CircuitBreaker");
        filter.addArg("name", serviceId);
        filter.addArg("fallbackUri", "forward:" + FallbackController.FALLBACK_PATH);
        filter.addArg("statusCodes", String.join(",", properties.resilience().circuitBreaker().statusCodes()));
        return filter;
    }

    /**
     * Retry limited to the configured methods, statuses and exceptions.
     */
    private FilterDefinition retryFilter() {
        GatewayProperties.Retry retry = properties.resilience().retry();
        FilterDefinition filter = new FilterDefinition();
        filter.setName("Retry");
        filter.addArg("retries", String.valueOf(retry.retries()));
        filter.addArg("methods", String.join(",", retry.methods().stream()
                .map(method -> method.trim().toUpperCase(Locale.ROOT))
                .toList()));
        filter.addArg("statuses", String.join(",", retry.statuses()));
        filter.addArg("exceptions", String.join(",", retry.exceptions()));
        filter.addArg("backoff.firstBackoff", retry.firstBackoff().toMillis() + "ms");
        filter.addArg("backoff.maxBackoff", retry.maxBackoff().toMillis() + "ms");
        filter.addArg("backoff.factor", String.valueOf(retry.factor()));
        return filter;
    }
}
