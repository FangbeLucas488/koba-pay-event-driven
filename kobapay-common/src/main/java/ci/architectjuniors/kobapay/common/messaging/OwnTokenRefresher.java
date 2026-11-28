package ci.architectjuniors.kobapay.common.messaging;

import java.util.Optional;

import org.springframework.core.convert.converter.Converter;
import org.springframework.security.authentication.AbstractAuthenticationToken;
import org.springframework.security.authentication.AuthenticationServiceException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.oauth2.core.OAuth2AuthorizationException;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.client.RestClientException;

import ci.architectjuniors.kobapay.common.security.KeycloakTokenEndpointClient.TokenRequestRejectedException;
import ci.architectjuniors.kobapay.common.security.MessageAuthenticator;
import ci.architectjuniors.kobapay.common.security.ServiceTokenProperties;
import ci.architectjuniors.kobapay.common.security.ServiceTokenProvider;
import ci.architectjuniors.kobapay.common.security.ServiceTokens;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

/**
 * Gives new tokens to a message that waited too long in a dead letter queue, but only when the message really was
 * published by this service.
 *
 * <p>Decision for one message ("queue grace period" = how long after its expiry the consumer still accepts a token,
 * 1 hour by default):
 * <ol>
 *   <li>the access token is still accepted by the consumer (not expired, or expired for less than the grace
 *       period): the message keeps its tokens;</li>
 *   <li>the access token is genuine (OAuth2: signature, issuer, audience, authorized party) but too old: the
 *       <b>refresh token of the message</b> is exchanged for a new access token (and a new refresh token);</li>
 *   <li>the refresh token is missing or refused by Keycloak (it has a limited lifetime too): a brand new pair is
 *       requested with the service credentials, so the message is not stuck forever;</li>
 *   <li>the access token is not genuine: the message is never given an identity it did not have.</li>
 * </ol>
 */
@Slf4j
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
     * @param serviceTokenProvider source of the new tokens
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
     * Decides which tokens a replayed message must carry.
     *
     * @param authorizationHeader current {@code Authorization} header of the message ({@code null} when absent)
     * @param refreshTokenHeader  current {@code X-Refresh-Token} header of the message ({@code null} when absent)
     * @return the new tokens when the access token is too old, empty when the message can keep its tokens
     * @throws AuthenticationException when the token is not one this service obtained from Keycloak: the message
     *                                 must not be replayed. An {@link AuthenticationServiceException} means that the
     *                                 check itself could not be done (Keycloak unreachable): keep the message and
     *                                 retry later
     */
    public Optional<ServiceTokens> refreshIfExpired(Object authorizationHeader, Object refreshTokenHeader) {
        try {
            withinGracePeriod.authenticate(authorizationHeader);
            return Optional.empty();
        } catch (AuthenticationServiceException unavailable) {
            throw unavailable;
        } catch (AuthenticationException notAcceptedAnymore) {
            // Expired or invalid: only the second check tells which. It throws when the token is not genuine.
            ignoringExpiry.authenticate(authorizationHeader);
            return Optional.of(renew(refreshTokenHeader));
        }
    }

    private ServiceTokens renew(Object refreshTokenHeader) {
        try {
            if (refreshTokenHeader != null) {
                try {
                    return serviceTokenProvider.refresh(MessageAuthenticator.asText(refreshTokenHeader));
                } catch (TokenRequestRejectedException refreshTokenExpired) {
                    log.warn("Refresh token of a parked message refused by Keycloak ({}): requesting a new pair",
                            refreshTokenExpired.getMessage());
                }
            } else {
                log.warn("A parked message has no refresh token: requesting a new pair");
            }
            return serviceTokenProvider.newMessageTokens();
        } catch (RestClientException | OAuth2AuthorizationException keycloakUnavailable) {
            throw new AuthenticationServiceException("Keycloak did not grant new tokens", keycloakUnavailable);
        }
    }
}
