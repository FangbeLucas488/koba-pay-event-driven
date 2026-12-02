package ci.architectjuniors.kobapay.gateway.configuration;

import java.time.Duration;
import java.util.List;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.validation.annotation.Validated;

import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;

/**
 * Settings of the gateway ({@code koba-pay.gateway.*}).
 *
 * @param allowedOrigins browser origins allowed to call the API (CORS), e.g.
 *                       the Angular front
 * @param resilience     fault tolerance applied to the routes that target a microservice
 */
@Validated
@ConfigurationProperties(prefix = "koba-pay.gateway")
public record GatewayProperties(
                @NotEmpty List<String> allowedOrigins,
                @NotNull @Valid @DefaultValue Resilience resilience) {

        /**
         * Fault tolerance settings. Every group has defaults, so the whole block is optional.
         */
        public record Resilience(
                        @NotNull @Valid @DefaultValue Retry retry,
                        @NotNull @Valid @DefaultValue CircuitBreaker circuitBreaker,
                        @NotNull @Valid @DefaultValue TimeLimiter timeLimiter) {
        }

        /**
         * @param retries      extra attempts after the first one
         * @param methods      the ONLY HTTP methods that may be replayed (idempotent ones)
         * @param firstBackoff pause before the first retry
         * @param maxBackoff   upper bound of the pause between two retries
         * @param factor       multiplier applied to the pause after each retry
         */
        public record Retry(
                        @Min(1) @DefaultValue("2") int retries,
                        @NotEmpty @DefaultValue("GET") List<String> methods,
                        @NotNull @DefaultValue("100ms") Duration firstBackoff,
                        @NotNull @DefaultValue("1s") Duration maxBackoff,
                        @Min(1) @DefaultValue("2") int factor) {
        }

        /**
         * @param slidingWindowSize               number of recent calls used to compute the failure rate
         * @param minimumNumberOfCalls            calls needed before the failure rate is evaluated
         * @param failureRateThreshold            percentage of failures that opens the circuit
         * @param waitDurationInOpenState         how long the circuit stays open before probing the service again
         * @param permittedCallsInHalfOpenState   probe calls allowed while half-open
         */
        public record CircuitBreaker(
                        @Min(1) @DefaultValue("20") int slidingWindowSize,
                        @Min(1) @DefaultValue("10") int minimumNumberOfCalls,
                        @DecimalMin("1") @DecimalMax("100") @DefaultValue("50") float failureRateThreshold,
                        @NotNull @DefaultValue("15s") Duration waitDurationInOpenState,
                        @Min(1) @DefaultValue("5") int permittedCallsInHalfOpenState) {
        }

        /**
         * @param timeout maximum duration of one client request, retries included
         */
        public record TimeLimiter(
                        @NotNull @DefaultValue("40s") Duration timeout) {
        }
}
