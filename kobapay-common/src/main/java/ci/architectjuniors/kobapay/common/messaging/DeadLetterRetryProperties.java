package ci.architectjuniors.kobapay.common.messaging;

import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.validation.annotation.Validated;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

/**
 * Settings of the dead letter retry job ({@code koba-pay.messaging.retry.*}).
 *
 * @param enabled      starts the job automatically with the application. When {@code false} the job is created but
 *                     idle: it can still be started with {@link DeadLetterRetryScheduler#start()}
 * @param interval     pause between the end of one run and the start of the next one
 * @param maxAttempts  how many times ONE message is sent to the main queue during a run before it is put back in the
 *                     dead letter queue until the next run
 * @param attemptPause pause between two attempts on the same message
 */
@Validated
@ConfigurationProperties(prefix = "koba-pay.messaging.retry")
public record DeadLetterRetryProperties(
        @DefaultValue("true") boolean enabled,
        @DefaultValue("30s") @NotNull Duration interval,
        @DefaultValue("5") @Min(1) int maxAttempts,
        @DefaultValue("200ms") @NotNull Duration attemptPause) {
}
