package ci.architectjuniors.kobapay.common.messaging;

import java.nio.charset.StandardCharsets;
import java.util.Optional;

import org.springframework.core.convert.converter.Converter;
import org.springframework.security.authentication.AbstractAuthenticationToken;
import org.springframework.security.authentication.AuthenticationServiceException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.oauth2.jwt.Jwt;

import ci.architectjuniors.kobapay.common.security.MessageAuthenticator;
import ci.architectjuniors.kobapay.common.security.ServiceTokenProperties;
import ci.architectjuniors.kobapay.common.security.ServiceTokenProvider;
import lombok.RequiredArgsConstructor;

/**
 * Gives a fresh service token to a message that waited in a dead letter queue, but only when the message really was
 * published by this service.
 *
 * <p>Two checks are made on the token of the message, both with OAuth2 (signature, issuer, audience and authorized
 * party are the ones of this service's own Keycloak client):
 * <ol>
 *   <li>{@code withinGracePeriod}: the token is still accepted by the consumer (not expired, or expired for less than
 *       {@code queue-grace-period}). The message keeps its token;</li>
 *   <li>{@code ignoringExpiry}: the token is genuine but too old. The message gets a fresh token from Keycloak.</li>
 * </ol>
 * A token that fails both checks was not issued to this service: the message is never given an identity it did not
 * have.
 */
@RequiredArgsConstructor
public class OwnTokenRefresher {

    private final MessageAuthenticator withinGracePeriod;
    private final MessageAuthenticator ignoringExpiry;
    private final ServiceTokenProvider serviceTokenProvider;

    /**
     * Builds the refresher of a service.
     *
     * @param properties           the {@code koba-pay.service-token.*} settings (they describe the OTHER service)
     * @param ownClientId          Keycloak client of this service: the audience and authorized party of its tokens
     * @param converter            turns a validated JWT into an {@code Authentication}
     * @param serviceTokenProvider source of the fresh tokens
     */
    public static OwnTokenRefresher create(ServiceTokenProperties properties, String ownClientId,
            Converter<Jwt, ? extends AbstractAuthenticationToken> converter,
            ServiceTokenProvider serviceTokenProvider) {
        // Same realm and keys, but the tokens we look for were issued to this service's own Keycloak client.
        ServiceTokenProperties own = new ServiceTokenProperties(
                properties.issuer(),
                properties.jwkSetUri(),
                ownClientId,
                ownClientId,
                properties.queueGracePeriod());
        return new OwnTokenRefresher(
                MessageAuthenticator.fromProperties(own, converter),
                MessageAuthenticator.fromPropertiesIgnoringExpiry(own, converter),
                serviceTokenProvider);
    }

    /**
     * Decides which {@code Authorization} header a replayed message must carry.
     *
     * @param authorizationHeader current header of the message ({@code null} when absent)
     * @return the new header value when the token is expired, empty when the current one can stay
     * @throws AuthenticationException when the token is not one this service obtained from Keycloak: the message
     *                                 must not be replayed. An {@link AuthenticationServiceException} means that the
     *                                 check itself could not be done (Keycloak unreachable)
     */
    public Optional<byte[]> refreshIfExpired(Object authorizationHeader) {
        try {
            withinGracePeriod.authenticate(authorizationHeader);
            return Optional.empty();
        } catch (AuthenticationServiceException unavailable) {
            throw unavailable;
        } catch (AuthenticationException notAcceptedAnymore) {
            // Expired or invalid: only the second check tells which. It throws when the token is not genuine.
            ignoringExpiry.authenticate(authorizationHeader);
            String fresh = BearerTokenPostProcessor.BEARER_PREFIX + serviceTokenProvider.serviceToken();
            return Optional.of(fresh.getBytes(StandardCharsets.UTF_8));
        }
    }
}
