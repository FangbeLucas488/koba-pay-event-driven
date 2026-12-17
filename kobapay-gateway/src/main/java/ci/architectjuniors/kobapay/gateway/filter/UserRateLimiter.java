package ci.architectjuniors.kobapay.gateway.filter;

import java.time.Duration;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;

import io.github.bucket4j.Bucket;
import io.github.bucket4j.ConsumptionProbe;

/**
 * Token bucket per user (Bucket4j): a user may make {@code maxAttempts} attempts per {@code window}.
 *
 * <p>The key is the user id read from the validated JWT, never an IP address or a value sent by the client. Every
 * attempt counts, even an invalid one, so enumerating phone numbers is slowed down too. The buckets live in
 * memory: with several gateway instances each one has its own quota.
 */
public class UserRateLimiter {

    private final int maxAttempts;
    private final Duration window;

    // A bucket idle for a full window is full again, so evicting it loses nothing and keeps memory bounded
    private final Cache<String, Bucket> buckets;

    public UserRateLimiter(int maxAttempts, Duration window) {
        this.maxAttempts = maxAttempts;
        this.window = window;
        this.buckets = Caffeine.newBuilder().expireAfterAccess(window).build();
    }

    /**
     * Takes one token from the bucket of the user.
     *
     * @return 0 if the attempt is allowed, otherwise the number of seconds to wait before the next one (at least 1)
     */
    public long secondsUntilAllowed(String userKey) {
        ConsumptionProbe probe = buckets.get(userKey, key -> newBucket()).tryConsumeAndReturnRemaining(1);
        if (probe.isConsumed()) {
            return 0;
        }
        long secondsUntilRefill = (probe.getNanosToWaitForRefill() + 999_999_999L) / 1_000_000_000L;
        return Math.max(1, secondsUntilRefill);
    }

    private Bucket newBucket() {
        return Bucket.builder()
                .addLimit(limit -> limit.capacity(maxAttempts).refillIntervally(maxAttempts, window))
                .build();
    }
}
