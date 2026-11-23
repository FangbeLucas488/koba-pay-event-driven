package ci.architectjuniors.kobapay.transmngt.configuration.properties;

import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.validation.annotation.Validated;

import jakarta.validation.constraints.Min;

/**
 * Publication policy of the wallet movement commands when the main queue refuses them (queue full).
 *
 * @param maxAttempts    number of publication attempts before the command is parked in the dead letter queue
 * @param retryDelay     pause between two attempts
 * @param confirmTimeout how long to wait for the broker to confirm (ack) or refuse (nack) one attempt
 */
@Validated
@ConfigurationProperties(prefix = "koba-pay.messaging")
public record MessagingProperties(
        @DefaultValue("10") @Min(1) int maxAttempts,
        @DefaultValue("500ms") Duration retryDelay,
        @DefaultValue("5s") Duration confirmTimeout) {
}