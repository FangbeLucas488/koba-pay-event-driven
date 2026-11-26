package ci.architectjuniors.kobapay.common.security;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.function.Supplier;

import org.springframework.core.convert.converter.Converter;
import org.springframework.security.authentication.AbstractAuthenticationToken;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.ProviderManager;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtClaimNames;
import org.springframework.security.oauth2.jwt.JwtClaimValidator;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtIssuerValidator;
import org.springframework.security.oauth2.jwt.JwtTimestampValidator;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.server.resource.InvalidBearerTokenException;
import org.springframework.security.oauth2.server.resource.authentication.BearerTokenAuthenticationToken;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationProvider;

import ci.architectjuniors.kobapay.common.messaging.BearerTokenPostProcessor;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;

/**
 * Authenticates a message the way the OAuth2 resource server authenticates an HTTP request: the JWT is read from
 * the {@code Authorization: Bearer ...} header and handed to Spring Security's {@link JwtAuthenticationProvider}
 * (the provider behind {@code BearerTokenAuthenticationFilter}). Nothing is parsed or verified by hand.
 *
 * <p>The result is a regular {@link Authentication} whose authorities are the token scopes ({@code SCOPE_xxx}),
 * so the consumer protects its business methods with {@code @PreAuthorize("hasAuthority('SCOPE_xxx')")}, exactly like
 * the HTTP routes. Run those methods through {@link #callAs} / {@link #runAs} so that the authentication is
 * available in the {@code SecurityContext} for the time of the call.
 *
 * <p>Failures are the standard Spring Security ones:
 * <ul>
 *   <li>{@link org.springframework.security.authentication.AuthenticationServiceException}: the token could not be
 *       checked (e.g. the Keycloak keys cannot be downloaded). Not the sender's fault: the message should be
 *       redelivered, not dropped;</li>
 *   <li>any other {@link org.springframework.security.core.AuthenticationException} (header missing or malformed,
 *       bad signature, expired, wrong issuer, audience or authorized party): the message must be rejected.</li>
 * </ul>
 *
 * <p>This class is not a {@code @Component} of the shared library: each consuming service declares the bean with
 * {@link #fromProperties}. The decoder is deliberately NOT exposed as a {@link JwtDecoder} bean, otherwise it would
 * replace the decoder that protects the HTTP routes of the service.
 */
@RequiredArgsConstructor(access = AccessLevel.PRIVATE)
public class MessageAuthenticator {

    private static final String AUTHORIZED_PARTY_CLAIM = "azp";

    private final AuthenticationManager authenticationManager;

    /**
     * Builds an authenticator checking the RS256 signature (realm public keys), the issuer, the audience, the
     * authorized party ({@code azp}) and the expiry, with the configured grace period for queued messages.
     *
     * @param converter turns the validated JWT into an {@code Authentication} (scopes become {@code SCOPE_xxx})
     */
    public static MessageAuthenticator fromProperties(ServiceTokenProperties properties,
                                                      Converter<Jwt, ? extends AbstractAuthenticationToken> converter) {
        return of(decoder(properties, new JwtTimestampValidator(properties.queueGracePeriod())), converter);
    }

    /**
     * Same checks as {@link #fromProperties} (signature, issuer, audience, authorized party) EXCEPT the expiry.
     *
     * <p>Only for the dead letter retry: a message that waited in a dead letter queue carries a token that has
     * expired. The retry proves the message really comes from this service (everything but the age of the token),
     * then replaces the token by a fresh one. The consumers never use this authenticator.
     */
    public static MessageAuthenticator fromPropertiesIgnoringExpiry(ServiceTokenProperties properties,
                                                                    Converter<Jwt, ? extends AbstractAuthenticationToken> converter) {
        OAuth2TokenValidator<Jwt> acceptAnyAge = jwt -> OAuth2TokenValidatorResult.success();
        return of(decoder(properties, acceptAnyAge), converter);
    }

    private static NimbusJwtDecoder decoder(ServiceTokenProperties properties,
                                            OAuth2TokenValidator<Jwt> timestampValidator) {
        NimbusJwtDecoder decoder = NimbusJwtDecoder.withJwkSetUri(properties.resolvedJwkSetUri()).build();
        decoder.setJwtValidator(new DelegatingOAuth2TokenValidator<Jwt>(
                timestampValidator,
                new JwtIssuerValidator(properties.issuer()),
                new JwtClaimValidator<List<String>>(JwtClaimNames.AUD,
                        audience -> audience != null && audience.contains(properties.audience())),
                new JwtClaimValidator<String>(AUTHORIZED_PARTY_CLAIM, properties.authorizedParty()::equals)));
        return decoder;
    }

    /** Builds an authenticator around any decoder (used by {@link #fromProperties} and by the tests). */
    public static MessageAuthenticator of(JwtDecoder decoder,
                                          Converter<Jwt, ? extends AbstractAuthenticationToken> converter) {
        JwtAuthenticationProvider provider = new JwtAuthenticationProvider(decoder);
        provider.setJwtAuthenticationConverter(converter);
        return new MessageAuthenticator(new ProviderManager(provider));
    }

    /**
     * Validates the JWT carried by the {@code Authorization} header of a message.
     *
     * @param authorizationHeader value of the header, normally {@code "Bearer <jwt>"}; {@code null} when absent
     * @return the authenticated caller, with one {@code SCOPE_xxx} authority per scope of the token
     * @throws org.springframework.security.core.AuthenticationException see the class documentation
     */
    public Authentication authenticate(Object authorizationHeader) {
        String token = extractBearerToken(authorizationHeader);
        return authenticationManager.authenticate(new BearerTokenAuthenticationToken(token));
    }

    /** Runs {@code action} with {@code authentication} in the {@code SecurityContext}, then always clears it. */
    public static <T> T callAs(Authentication authentication, Supplier<T> action) {
        SecurityContext context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(authentication);
        SecurityContextHolder.setContext(context);
        try {
            return action.get();
        } finally {
            // The listener thread is reused: never leave this context for the next message.
            SecurityContextHolder.clearContext();
        }
    }

    /** Same as {@link #callAs} for an action without result. */
    public static void runAs(Authentication authentication, Runnable action) {
        callAs(authentication, () -> {
            action.run();
            return null;
        });
    }

    private static String extractBearerToken(Object header) {
        if (header == null) {
            throw new InvalidBearerTokenException("Authorization header is absent from the message");
        }
        String value = asText(header);
        if (!value.regionMatches(true, 0, BearerTokenPostProcessor.BEARER_PREFIX, 0,
                BearerTokenPostProcessor.BEARER_PREFIX.length())) {
            // Never print the value: it may be a credential. The type and the length are enough to diagnose.
            throw new InvalidBearerTokenException("Authorization header is present (" + header.getClass().getSimpleName()
                    + ", " + value.length() + " characters) but is not a Bearer token");
        }
        String token = value.substring(BearerTokenPostProcessor.BEARER_PREFIX.length()).trim();
        if (token.isEmpty()) {
            throw new InvalidBearerTokenException("Empty bearer token");
        }
        return token;
    }

    /**
     * A header longer than 1024 characters (a JWT often is) is not always given back as a {@code String} by the
     * RabbitMQ client: it can be a stream. Both forms are read here.
     */
    private static String asText(Object header) {
        if (header instanceof CharSequence text) {
            return text.toString();
        }
        if (header instanceof byte[] bytes) {
            return new String(bytes, StandardCharsets.UTF_8);
        }
        if (header instanceof InputStream stream) {
            try (stream) {
                return new String(stream.readAllBytes(), StandardCharsets.UTF_8);
            } catch (IOException unreadable) {
                throw new InvalidBearerTokenException("Unreadable Authorization header", unreadable);
            }
        }
        return header.toString();
    }
}