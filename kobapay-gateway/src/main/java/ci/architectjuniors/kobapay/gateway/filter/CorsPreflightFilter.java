package ci.architectjuniors.kobapay.gateway.filter;

import java.util.List;

import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.reactive.CorsConfigurationSource;
import org.springframework.web.cors.reactive.CorsUtils;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.server.WebFilter;
import org.springframework.web.server.WebFilterChain;

import reactor.core.publisher.Mono;

@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class CorsPreflightFilter implements WebFilter {

    private final CorsConfigurationSource configurationSource;

    public CorsPreflightFilter(CorsConfigurationSource configurationSource) {
        this.configurationSource = configurationSource;
    }

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, WebFilterChain chain) {
        if (!CorsUtils.isPreFlightRequest(exchange.getRequest())) {
            return chain.filter(exchange);
        }

        CorsConfiguration configuration = configurationSource.getCorsConfiguration(exchange);
        String origin = exchange.getRequest().getHeaders().getOrigin();
        String method = exchange.getRequest().getHeaders().getAccessControlRequestMethod() == null
                ? null
                : exchange.getRequest().getHeaders().getAccessControlRequestMethod().name();

        if (configuration == null
                || origin == null
                || configuration.getAllowedOrigins() == null
                || !configuration.getAllowedOrigins().contains(origin)
                || method == null
                || configuration.getAllowedMethods() == null
                || !configuration.getAllowedMethods().contains(method)) {
            exchange.getResponse().setStatusCode(HttpStatus.FORBIDDEN);
            return exchange.getResponse().setComplete();
        }

        HttpHeaders headers = exchange.getResponse().getHeaders();
        headers.setAccessControlAllowOrigin(origin);
        headers.setAccessControlAllowMethods(configuration.getAllowedMethods().stream()
                .map(HttpMethod::valueOf)
                .toList());
        headers.setAccessControlAllowHeaders(configuration.getAllowedHeaders() == null
                ? List.of()
                : configuration.getAllowedHeaders());
        headers.setAccessControlExposeHeaders(configuration.getExposedHeaders() == null
                ? List.of()
                : configuration.getExposedHeaders());
        headers.setAccessControlMaxAge(configuration.getMaxAge() == null ? 0 : configuration.getMaxAge());
        exchange.getResponse().setStatusCode(HttpStatus.OK);
        return exchange.getResponse().setComplete();
    }
}
