package ci.architectjuniors.kobapay.gateway.configuration;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.util.pattern.PathPatternParser;

import ci.architectjuniors.kobapay.gateway.filter.GatewayErrorWriter;
import ci.architectjuniors.kobapay.gateway.filter.TransferRateLimitFilter;
import ci.architectjuniors.kobapay.gateway.filter.UserRateLimiter;

/**
 * Wires the transfer rate limit of the gateway (it used to live in transaction-management-service).
 */
@Configuration
@EnableConfigurationProperties(TransferRateLimitProperties.class)
public class RateLimitConfig {

    @Bean
    TransferRateLimitFilter transferRateLimitFilter(TransferRateLimitProperties properties, GatewayErrorWriter errors) {
        return new TransferRateLimitFilter(
                PathPatternParser.defaultInstance.parse(properties.path()),
                new UserRateLimiter(properties.maxAttempts(), properties.window()),
                errors);
    }
}
