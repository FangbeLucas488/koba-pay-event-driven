package ci.architectjuniors.kobapay.common.security;

import java.time.Instant;

/**
 * Pair of tokens granted by Keycloak to a service account.
 *
 * <p>The access token is the JWT that travels in the {@code Authorization} header of a message. The refresh token
 * travels in its own header and is only used by the dead letter retry, to replace an access token that waited too
 * long in a queue.
 *
 * @param accessToken      JWT presented to the consumer
 * @param refreshToken     token used to get a new access token; {@code null} when Keycloak did not issue one
 * @param accessExpiresAt  instant the access token expires
 */
public record ServiceTokens(String accessToken, String refreshToken, Instant accessExpiresAt) {

    @Override
    public String toString() {
        // Never print credentials.
        return "ServiceTokens[accessExpiresAt=" + accessExpiresAt + ", hasRefreshToken=" + (refreshToken != null) + "]";
    }
}
