package ci.architectjuniors.kobapay.gateway.configuration;

import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.validation.annotation.Validated;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

/**
 * Limit applied to the transfer attempts of ONE user ({@code koba-pay.gateway.rate-limit.transfer.*}).
 *
 * @param path        public path of the transfer creation, as a Spring path pattern; only POST requests are counted
 *                    (the reversal route {@code .../transfers/{ref}/reversal} is an admin action, not concerned)
 * @param maxAttempts attempts allowed inside the window
 * @param window      length of the window
 */
@Validated
@ConfigurationProperties(prefix = "koba-pay.gateway.rate-limit.transfer")
public record TransferRateLimitProperties(
        @NotBlank @DefaultValue("/api/v1/transaction-management-service/transfers") String path,
        @Min(1) @DefaultValue("5") int maxAttempts,
        @NotNull @DefaultValue("1m") Duration window) {
}
