package ci.architectjuniors.kobapay.transmngt.exception;

import lombok.Getter;

/**
 * Thrown when a user sends too many requests in a short time (HTTP 429).
 */
@Getter
public class RateLimitExceededException extends RuntimeException {

    private final long retryAfterSeconds;

    public RateLimitExceededException(long retryAfterSeconds) {
        super("Trop de tentatives de transfert. Réessayez dans %d secondes.".formatted(retryAfterSeconds));
        this.retryAfterSeconds = retryAfterSeconds;
    }
}
