package ci.architectjuniors.kobapay.transmngt.service.ratelimit;

import ci.architectjuniors.kobapay.transmngt.configuration.properties.TransferRateLimitProperties;
import ci.architectjuniors.kobapay.transmngt.exception.RateLimitExceededException;
import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import io.github.bucket4j.Bucket;
import io.github.bucket4j.ConsumptionProbe;
import org.springframework.stereotype.Component;

/**
 * Token bucket per user (Bucket4j): a user may start {@code maxAttempts}
 * transfers per {@code window}.
 *
 * <p>
 * The key is the user id read from the JWT, never an IP address or a value sent
 * by the client.
 * Every attempt counts, even an invalid one, so enumerating phone numbers is
 * slowed down too.
 * The buckets live in memory: with several instances of this service each one
 * has its own quota.
 */
@Component
public class TransferRateLimiter {

    private final TransferRateLimitProperties properties;

    // A bucket idle for a full window is full again, so evicting it loses nothing
    // and keeps memory bounded
    private final Cache<Long, Bucket> buckets;

    public TransferRateLimiter(TransferRateLimitProperties properties) {
        this.properties = properties;
        this.buckets = Caffeine.newBuilder().expireAfterAccess(properties.window()).build();
    }

    /**
     * Takes one token from the bucket of the user.
     *
     * @throws RateLimitExceededException when the bucket is empty
     */
    public void acquire(Long userId) {
        ConsumptionProbe probe = buckets.get(userId, id -> newBucket()).tryConsumeAndReturnRemaining(1);
        if (!probe.isConsumed()) {
            long secondsUntilRefill = (probe.getNanosToWaitForRefill() + 999_999_999L) / 1_000_000_000L;
            throw new RateLimitExceededException(Math.max(1, secondsUntilRefill));
        }
    }

    private Bucket newBucket() {
        return Bucket.builder()
                .addLimit(limit -> limit.capacity(properties.maxAttempts())
                        .refillIntervally(properties.maxAttempts(), properties.window()))
                .build();
    }
}
