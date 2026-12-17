package ci.architectjuniors.kobapay.gateway.filter;

import java.util.Optional;

import org.springframework.cloud.gateway.filter.GatewayFilterChain;
import org.springframework.cloud.gateway.filter.GlobalFilter;
import org.springframework.core.Ordered;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.server.reactive.ServerHttpRequest;
import org.springframework.security.core.context.ReactiveSecurityContextHolder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.util.pattern.PathPattern;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import reactor.core.publisher.Mono;

/**
 * Limits the number of transfers one user can start: {@code POST} on the transfer path only, answered with a 429 and a
 * {@code Retry-After} header once the quota is used up.
 *
 * <p>It runs after the security chain, so the request is already authenticated (an anonymous request got its 401
 * before). The user is identified by the {@code user_id} claim of the validated JWT, falling back on the token
 * subject for a token without it.
 */
@Slf4j
@RequiredArgsConstructor
public class TransferRateLimitFilter implements GlobalFilter, Ordered {

    /** Custom claim added by the Keycloak realm: the KobaPay user id. */
    private static final String USER_ID_CLAIM = "user_id";

    private final PathPattern transferPath;
    private final UserRateLimiter rateLimiter;
    private final GatewayErrorWriter errors;

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, GatewayFilterChain chain) {
        ServerHttpRequest request = exchange.getRequest();
        if (!HttpMethod.POST.equals(request.getMethod())
                || !transferPath.matches(request.getPath().pathWithinApplication())) {
            return chain.filter(exchange);
        }
        // Optional, not switchIfEmpty: chain.filter() itself completes empty and would run the chain twice
        return currentUserKey()
                .map(Optional::of)
                .defaultIfEmpty(Optional.empty())
                .flatMap(userKey -> userKey.isPresent()
                        ? limit(exchange, chain, userKey.get())
                        : chain.filter(exchange));
    }

    private Mono<Void> limit(ServerWebExchange exchange, GatewayFilterChain chain, String userKey) {
        long retryAfterSeconds = rateLimiter.secondsUntilAllowed(userKey);
        if (retryAfterSeconds == 0) {
            return chain.filter(exchange);
        }
        log.warn("Transfer rate limit exceeded for user {} (retry in {} s)", userKey, retryAfterSeconds);
        exchange.getResponse().getHeaders().set(HttpHeaders.RETRY_AFTER, String.valueOf(retryAfterSeconds));
        return errors.write(exchange, HttpStatus.TOO_MANY_REQUESTS,
                "Trop de tentatives de transfert. Réessayez dans %d secondes.".formatted(retryAfterSeconds));
    }

    /** Empty when the request is not authenticated with a JWT. */
    private static Mono<String> currentUserKey() {
        return ReactiveSecurityContextHolder.getContext()
                .flatMap(context -> Mono.justOrEmpty(context.getAuthentication()))
                .filter(JwtAuthenticationToken.class::isInstance)
                .cast(JwtAuthenticationToken.class)
                .map(authentication -> {
                    Object userId = authentication.getToken().getClaim(USER_ID_CLAIM);
                    return userId != null ? userId.toString() : authentication.getToken().getSubject();
                });
    }

    @Override
    public int getOrder() {
        // Early: a refused request should not cost a route lookup or a call to the service
        return Ordered.HIGHEST_PRECEDENCE + 1000;
    }
}
