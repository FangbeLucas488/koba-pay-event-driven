package ci.architectjuniors.kobapay.transmngt.configuration.properties;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.validation.annotation.Validated;

import java.time.Duration;

/**
 * Limit applied to the transfer attempts of ONE user.
 *
 * @param maxAttempts attempts allowed inside the window
 * @param window      length of the sliding window
 */
@Validated
@ConfigurationProperties(prefix = "koba-pay.rate-limit.transfer")
public record TransferRateLimitProperties(
        @DefaultValue("5") @Min(1) int maxAttempts,
        @DefaultValue("1m") @NotNull Duration window) {
}
