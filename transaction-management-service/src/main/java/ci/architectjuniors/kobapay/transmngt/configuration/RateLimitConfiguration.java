package ci.architectjuniors.kobapay.transmngt.configuration;

import ci.architectjuniors.kobapay.transmngt.configuration.properties.TransferRateLimitProperties;
import ci.architectjuniors.kobapay.transmngt.service.ratelimit.TransferRateLimiter;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/**
 * Applies the transfer rate limit to {@code POST /transfers} only (the reversal
 * route
 * {@code /transfers/{ref}/reversal} is an admin action and is not concerned).
 */
@Configuration
@EnableConfigurationProperties(TransferRateLimitProperties.class)
@RequiredArgsConstructor
public class RateLimitConfiguration implements WebMvcConfigurer {

    private final TransferRateLimiter rateLimiter;

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(new TransferRateLimitInterceptor(rateLimiter)).addPathPatterns("/transfers");
    }
}
