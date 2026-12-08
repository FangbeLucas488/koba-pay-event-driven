package ci.architectjuniors.kobapay.gateway.filter;

import org.springframework.cloud.gateway.filter.GatewayFilter;
import org.springframework.cloud.gateway.filter.factory.AbstractGatewayFilterFactory;
import org.springframework.stereotype.Component;

import lombok.extern.slf4j.Slf4j;

/**
 * Logs every attempt sent to a service. Placed AFTER the {@code Retry} filter in the route, it runs once per
 * attempt: three "attempt" lines for one client request means the gateway retried twice.
 */
@Slf4j
@Component
public class AttemptLogGatewayFilterFactory extends AbstractGatewayFilterFactory<Object> {

    private static final String ATTEMPT_ATTR = "kobapay.attempt";

    public AttemptLogGatewayFilterFactory() {
        super(Object.class);
    }

    @Override
    public GatewayFilter apply(Object config) {
        return (exchange, chain) -> {
            int attempt = exchange.getAttributeOrDefault(ATTEMPT_ATTR, 0) + 1;
            exchange.getAttributes().put(ATTEMPT_ATTR, attempt);
            String call = exchange.getRequest().getMethod() + " " + exchange.getRequest().getURI().getPath();
            log.info("GATEWAY attempt #{} -> {}", attempt, call);
            return chain.filter(exchange)
                    .doOnSuccess(done -> log.info("GATEWAY attempt #{} <- {} | status {}", attempt, call,
                            exchange.getResponse().getStatusCode()))
                    .doOnError(error -> log.warn("GATEWAY attempt #{} failed {} | cause: {}", attempt, call,
                            String.valueOf(error)));
        };
    }
}
