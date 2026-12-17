package ci.architectjuniors.kobapay.gateway.filter;

import java.time.Instant;

import org.springframework.core.io.buffer.DataBuffer;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.server.reactive.ServerHttpResponse;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;

import lombok.RequiredArgsConstructor;
import reactor.core.publisher.Mono;
import tools.jackson.databind.json.JsonMapper;

/**
 * Writes an error answered by the gateway itself (401, 403, 429) with the same JSON body as the other gateway
 * errors and as the {@code ApiError} of the services, so the front-end handles one single error format.
 */
@Component
@RequiredArgsConstructor
public class GatewayErrorWriter {

    private final JsonMapper jsonMapper;

    /**
     * Completes the response. The caller may add headers (e.g. {@code Retry-After}) to the response beforehand.
     */
    public Mono<Void> write(ServerWebExchange exchange, HttpStatus status, String message) {
        ServerHttpResponse response = exchange.getResponse();
        response.setStatusCode(status);
        response.getHeaders().setContentType(MediaType.APPLICATION_JSON);

        FallbackController.GatewayError body = new FallbackController.GatewayError(
                Instant.now(), status.value(), status.getReasonPhrase(), message,
                exchange.getRequest().getPath().value());
        DataBuffer buffer = response.bufferFactory().wrap(jsonMapper.writeValueAsBytes(body));
        return response.writeWith(Mono.just(buffer));
    }
}
