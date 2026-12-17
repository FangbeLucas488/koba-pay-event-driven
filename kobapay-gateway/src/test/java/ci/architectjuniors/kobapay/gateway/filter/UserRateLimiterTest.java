package ci.architectjuniors.kobapay.gateway.filter;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;

import org.junit.jupiter.api.Test;

class UserRateLimiterTest {

    private static final Duration WINDOW = Duration.ofMinutes(1);

    @Test
    void attemptsOverTheQuotaAreRefusedWithTheTimeToWait() {
        UserRateLimiter limiter = new UserRateLimiter(2, WINDOW);

        assertThat(limiter.secondsUntilAllowed("10")).isZero();
        assertThat(limiter.secondsUntilAllowed("10")).isZero();

        assertThat(limiter.secondsUntilAllowed("10")).isBetween(1L, WINDOW.toSeconds());
    }

    @Test
    void eachUserHasHisOwnQuota() {
        UserRateLimiter limiter = new UserRateLimiter(1, WINDOW);

        assertThat(limiter.secondsUntilAllowed("10")).isZero();
        assertThat(limiter.secondsUntilAllowed("10")).isPositive();

        assertThat(limiter.secondsUntilAllowed("11")).isZero();
    }
}
