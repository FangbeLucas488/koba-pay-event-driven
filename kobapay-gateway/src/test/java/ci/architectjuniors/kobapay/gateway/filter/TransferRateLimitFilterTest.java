package ci.architectjuniors.kobapay.gateway.filter;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.cloud.gateway.filter.GatewayFilterChain;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.mock.web.server.MockServerWebExchange;
import org.springframework.security.core.context.ReactiveSecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.util.pattern.PathPatternParser;

import reactor.core.publisher.Mono;
import tools.jackson.databind.json.JsonMapper;

class TransferRateLimitFilterTest {

    private static final String TRANSFERS = "/api/v1/transaction-management-service/transfers";
    private static final int MAX_ATTEMPTS = 2;

    private final AtomicInteger forwarded = new AtomicInteger();
    private final GatewayFilterChain chain = exchange -> Mono.fromRunnable(forwarded::incrementAndGet);

    private TransferRateLimitFilter filter;

    @BeforeEach
    void setUp() {
        filter = new TransferRateLimitFilter(
                PathPatternParser.defaultInstance.parse(TRANSFERS),
                new UserRateLimiter(MAX_ATTEMPTS, Duration.ofMinutes(1)),
                new GatewayErrorWriter(JsonMapper.builder().build()));
    }

    @Test
    void transferOverTheQuota_isRefusedWith429AndRetryAfter() {
        callAs(10L, MockServerHttpRequest.post(TRANSFERS));
        callAs(10L, MockServerHttpRequest.post(TRANSFERS));

        MockServerWebExchange refused = callAs(10L, MockServerHttpRequest.post(TRANSFERS));

        assertThat(refused.getResponse().getStatusCode()).isEqualTo(HttpStatus.TOO_MANY_REQUESTS);
        assertThat(refused.getResponse().getHeaders().getFirst(HttpHeaders.RETRY_AFTER)).isNotNull();
        assertThat(refused.getResponse().getBodyAsString().block()).contains("\"status\":429");
        assertThat(forwarded).hasValue(MAX_ATTEMPTS); // the refused request never reached the service
    }

    @Test
    void quotaIsPerUser() {
        callAs(10L, MockServerHttpRequest.post(TRANSFERS));
        callAs(10L, MockServerHttpRequest.post(TRANSFERS));

        MockServerWebExchange otherUser = callAs(11L, MockServerHttpRequest.post(TRANSFERS));

        assertThat(otherUser.getResponse().getStatusCode()).isNull();
        assertThat(forwarded).hasValue(MAX_ATTEMPTS + 1);
    }

    @Test
    void requestsThatAreNotATransferCreationAreNeverLimited() {
        for (int attempt = 0; attempt < MAX_ATTEMPTS * 3; attempt++) {
            callAs(10L, MockServerHttpRequest.get(TRANSFERS));
            callAs(10L, MockServerHttpRequest.post(TRANSFERS + "/3f2b8c1e/reversal"));
        }

        assertThat(forwarded).hasValue(MAX_ATTEMPTS * 3 * 2);
    }

    private MockServerWebExchange callAs(long userId, MockServerHttpRequest.BaseBuilder<?> request) {
        MockServerWebExchange exchange = MockServerWebExchange.from(request.build());
        Jwt jwt = Jwt.withTokenValue("token")
                .header("alg", "RS256")
                .subject("kc-" + userId)
                .claim("user_id", userId)
                .build();
        filter.filter(exchange, chain)
                .contextWrite(ReactiveSecurityContextHolder.withAuthentication(new JwtAuthenticationToken(jwt)))
                .block();
        return exchange;
    }
}
