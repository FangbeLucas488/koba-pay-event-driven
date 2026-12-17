package ci.architectjuniors.kobapay.gateway.configuration;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.oauth2.jwt.NimbusReactiveJwtDecoder;
import org.springframework.security.oauth2.jwt.ReactiveJwtDecoder;

/**
 * Decoder of the Keycloak access tokens: RS256 signature checked against the realm public keys, expiry and issuer.
 */
@Configuration
@EnableConfigurationProperties(GatewaySecurityProperties.class)
public class JwtDecoderConfig {

    /**
     * The keys are downloaded lazily from the JWKS endpoint and cached, so the gateway can start before Keycloak.
     */
    @Bean
    ReactiveJwtDecoder reactiveJwtDecoder(GatewaySecurityProperties properties) {
        NimbusReactiveJwtDecoder decoder = NimbusReactiveJwtDecoder.withJwkSetUri(properties.jwkSetUri()).build();
        decoder.setJwtValidator(JwtValidators.createDefaultWithIssuer(properties.issuer()));
        return decoder;
    }
}
