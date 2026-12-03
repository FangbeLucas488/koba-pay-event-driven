package ci.architectjuniors.kobapay.gateway.filter;

import java.net.URI;
import java.time.Instant;
import java.util.Set;
import java.util.concurrent.TimeoutException;

import org.springframework.cloud.gateway.support.ServerWebExchangeUtils;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ServerWebExchange;

import lombok.extern.slf4j.Slf4j;
import reactor.core.publisher.Mono;

/**
 * Answer sent when the circuit breaker of a route gives up: the service is unreachable, too slow
 * (time limiter) or its circuit is open. The body has the same shape as the {@code ApiError} of the services,
 * so the front-end handles one single error format.
 */
@Slf4j
@RestController
public class FallbackController {

    /** Path used as {@code fallbackUri} by the service routes. */
    public static final String FALLBACK_PATH = "/fallback/service-unavailable";

    /**
     * @param timestamp when the error happened
     * @param status    HTTP status code
     * @param error     HTTP reason phrase
     * @param message   explanation for the end user
     * @param path      path called by the client
     */
    public record GatewayError(Instant timestamp, int status, String error, String message, String path) {
    }

    @RequestMapping(FALLBACK_PATH)
    public Mono<ResponseEntity<GatewayError>> serviceUnavailable(ServerWebExchange exchange) {
        Throwable cause = exchange.getAttribute(ServerWebExchangeUtils.CIRCUITBREAKER_EXECUTION_EXCEPTION_ATTR);
        boolean timedOut = cause instanceof TimeoutException;
        HttpStatus status = timedOut ? HttpStatus.GATEWAY_TIMEOUT : HttpStatus.SERVICE_UNAVAILABLE;
        String path = originalPath(exchange);

        log.warn("Fallback {} for {} | cause: {}", status.value(), path,
                cause == null ? "unknown" : cause.getClass().getSimpleName());

        String message = timedOut
                ? "Le service met trop de temps à répondre, veuillez réessayer"
                : "Le service est momentanément indisponible, veuillez réessayer";
        GatewayError body = new GatewayError(Instant.now(), status.value(), status.getReasonPhrase(), message, path);
        return Mono.just(ResponseEntity.status(status).contentType(MediaType.APPLICATION_JSON).body(body));
    }

    /** The request has been forwarded to the fallback path: the path the client really called is kept aside. */
    private static String originalPath(ServerWebExchange exchange) {
        Set<URI> originalUrls = exchange.getAttribute(ServerWebExchangeUtils.GATEWAY_ORIGINAL_REQUEST_URL_ATTR);
        if (originalUrls == null || originalUrls.isEmpty()) {
            return exchange.getRequest().getPath().value();
        }
        return originalUrls.iterator().next().getPath();
    }
}
