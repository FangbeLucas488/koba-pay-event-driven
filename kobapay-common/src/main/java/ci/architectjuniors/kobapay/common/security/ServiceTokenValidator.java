package ci.architectjuniors.kobapay.common.security;

import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import lombok.RequiredArgsConstructor;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtClaimNames;
import org.springframework.security.oauth2.jwt.JwtClaimValidator;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtIssuerValidator;
import org.springframework.security.oauth2.jwt.JwtTimestampValidator;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;

/**
 * Validates an inter-service authentication JWT and extracts its scopes.
 *
 * <p>This class is not a {@code @Component} of the shared library: each consuming service declares the bean
 * with {@link #fromProperties}. The decoder is deliberately NOT exposed as a {@code JwtDecoder} bean, otherwise
 * it would replace the decoder that protects the HTTP routes of the service.
 */
@RequiredArgsConstructor
public class ServiceTokenValidator {

    private final JwtDecoder serviceTokenDecoder;

    /**
     * Builds a validator checking the RS256 signature (realm public keys), the issuer, the audience, the
     * authorized party ({@code azp}) and the expiry, with the configured grace period for queued commands.
     */
    public static ServiceTokenValidator fromProperties(ServiceTokenProperties properties) {
        NimbusJwtDecoder decoder = NimbusJwtDecoder.withJwkSetUri(properties.resolvedJwkSetUri()).build();
        decoder.setJwtValidator(new DelegatingOAuth2TokenValidator<Jwt>(
                new JwtTimestampValidator(properties.queueGracePeriod()),
                new JwtIssuerValidator(properties.issuer()),
                new JwtClaimValidator<List<String>>(JwtClaimNames.AUD,
                        audience -> audience != null && audience.contains(properties.audience())),
                new JwtClaimValidator<String>("azp", properties.authorizedParty()::equals)));
        return new ServiceTokenValidator(decoder);
    }

    /**
     * Validates the token and returns its scopes.
     *
     * @param token raw JWT (without the "Bearer " prefix)
     * @return the validated {@link ServiceToken}
     * @throws org.springframework.security.oauth2.jwt.BadJwtException if the token is invalid (signature,
     *         expiration, issuer, audience, authorized party)
     */
    public ServiceToken validate(String token) {
        Jwt jwt = serviceTokenDecoder.decode(token);
        return new ServiceToken(extractScopes(jwt));
    }

    private static Set<String> extractScopes(Jwt jwt) {
        Object raw = jwt.getClaim("scope");
        if (raw instanceof String text) {
            return Arrays.stream(text.split("\\s+"))
                    .filter(s -> !s.isBlank())
                    .collect(Collectors.toSet());
        }
        return Set.of();
    }
}