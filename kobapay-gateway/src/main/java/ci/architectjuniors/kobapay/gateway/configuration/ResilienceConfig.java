package ci.architectjuniors.kobapay.gateway.configuration;

import org.springframework.cloud.circuitbreaker.resilience4j.ReactiveResilience4JCircuitBreakerFactory;
import org.springframework.cloud.circuitbreaker.resilience4j.Resilience4JConfigBuilder;
import org.springframework.cloud.client.circuitbreaker.Customizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import io.github.resilience4j.circuitbreaker.CircuitBreakerConfig;
import io.github.resilience4j.circuitbreaker.CircuitBreakerConfig.SlidingWindowType;
import io.github.resilience4j.timelimiter.TimeLimiterConfig;
import lombok.extern.slf4j.Slf4j;

/**
 * Circuit breaker and time limiter settings shared by every service route.
 *
 * <p>The "CircuitBreaker" route filter creates one circuit breaker per service (the filter is given the service id
 * as name) and all of them use the configuration below. The Resilience4j default time limiter is only one second,
 * which is why it must be set explicitly here.
 */
@Slf4j
@Configuration
public class ResilienceConfig {

    @Bean
    Customizer<ReactiveResilience4JCircuitBreakerFactory> defaultCircuitBreakerCustomizer(
            GatewayProperties properties) {
        GatewayProperties.CircuitBreaker breaker = properties.resilience().circuitBreaker();
        GatewayProperties.TimeLimiter limiter = properties.resilience().timeLimiter();

        CircuitBreakerConfig circuitBreakerConfig = CircuitBreakerConfig.custom()
                .slidingWindowType(SlidingWindowType.COUNT_BASED)
                .slidingWindowSize(breaker.slidingWindowSize())
                .minimumNumberOfCalls(breaker.minimumNumberOfCalls())
                .failureRateThreshold(breaker.failureRateThreshold())
                .waitDurationInOpenState(breaker.waitDurationInOpenState())
                .permittedNumberOfCallsInHalfOpenState(breaker.permittedCallsInHalfOpenState())
                .enableAutomaticTransitionFromOpenToHalfOpen()
                .build();

        TimeLimiterConfig timeLimiterConfig = TimeLimiterConfig.custom()
                .timeoutDuration(limiter.timeout())
                .build();

        return factory -> {
            // Log every circuit state change (CLOSED -> OPEN -> HALF_OPEN ...)
            factory.getCircuitBreakerRegistry().getEventPublisher().onEntryAdded(added ->
                    added.getAddedEntry().getEventPublisher().onStateTransition(event ->
                            log.warn("CIRCUIT '{}' : {}", event.getCircuitBreakerName(), event.getStateTransition())));
            factory.configureDefault(id -> new Resilience4JConfigBuilder(id)
                    .circuitBreakerConfig(circuitBreakerConfig)
                    .timeLimiterConfig(timeLimiterConfig)
                    .build());
        };
    }
}
