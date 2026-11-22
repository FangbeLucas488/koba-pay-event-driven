package ci.architectjuniors.kobapay.transmngt.configuration;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import ci.architectjuniors.kobapay.common.security.ServiceTokenProperties;
import ci.architectjuniors.kobapay.common.security.ServiceTokenValidator;

/**
 * Validator of the tokens sent by user-wallet-service with its wallet movement results. Its decoder is kept
 * private on purpose: a second {@code JwtDecoder} bean would replace the one that validates user tokens.
 */
@Configuration
@EnableConfigurationProperties(ServiceTokenProperties.class)
public class ServiceTokenConfig {

    @Bean
    ServiceTokenValidator serviceTokenValidator(ServiceTokenProperties properties) {
        return ServiceTokenValidator.fromProperties(properties);
    }
}
