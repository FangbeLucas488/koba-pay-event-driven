package ci.architectjuniors.kobapay.transmngt.service;

import ci.architectjuniors.kobapay.transmngt.configuration.properties.TransferRateLimitProperties;
import ci.architectjuniors.kobapay.transmngt.exception.RateLimitExceededException;
import ci.architectjuniors.kobapay.transmngt.service.ratelimit.TransferRateLimiter;
import org.junit.jupiter.api.Test;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class TransferRateLimiterTest {

    private final TransferRateLimiter limiter =
            new TransferRateLimiter(new TransferRateLimitProperties(5, Duration.ofMinutes(1)));

    @Test
    void sixthAttemptInTheWindowIsRejected() {
        for (int attempt = 0; attempt < 5; attempt++) {
            limiter.acquire(1L);
        }

        assertThatThrownBy(() -> limiter.acquire(1L)).isInstanceOf(RateLimitExceededException.class);
    }

    @Test
    void eachUserHasHisOwnQuota() {
        for (int attempt = 0; attempt < 5; attempt++) {
            limiter.acquire(1L);
        }

        assertThatCode(() -> limiter.acquire(2L)).doesNotThrowAnyException();
    }
}
