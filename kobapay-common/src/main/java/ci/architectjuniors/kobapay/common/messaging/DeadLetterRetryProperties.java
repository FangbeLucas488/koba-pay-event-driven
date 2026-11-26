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
 * @param enabled       turns the job off (e.g. in a test or during an incident)
 * @param queueCapacity maximum length of the main queue. It is set by a RabbitMQ policy, which the application cannot
 *                      read: keep this value equal to the {@code max-length} of the policy. It is the number of
 *                      messages moved back to the main queue at each run
 * @param interval      pause between two runs of the job
 */
@Validated
@ConfigurationProperties(prefix = "koba-pay.messaging.retry")
public record DeadLetterRetryProperties(
        @DefaultValue("true") boolean enabled,
        @DefaultValue("3") @Min(1) int queueCapacity,
        @DefaultValue("5s") @NotNull Duration interval) {
}
