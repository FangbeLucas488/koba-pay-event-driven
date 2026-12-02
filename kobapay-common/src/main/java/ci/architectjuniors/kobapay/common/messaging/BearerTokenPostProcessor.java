package ci.architectjuniors.kobapay.common.messaging;

import java.nio.charset.StandardCharsets;

import org.springframework.amqp.AmqpException;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessagePostProcessor;

import ci.architectjuniors.kobapay.common.security.ServiceTokens;
import lombok.AllArgsConstructor;
import lombok.NonNull;

/**
 * Puts the inter-service tokens in the headers of an outgoing message, the same way an HTTP client would. The tokens
 * are transport metadata: they are never part of the business payload.
 *
 * <ul>
 *   <li>{@code Authorization: Bearer <access token>}: read by the consumer ({@link BearerTokenPreProcessor});</li>
 *   <li>{@code X-Refresh-Token: <refresh token>}: never read by the consumer. Only the sender uses it
 *       ({@link BearerTokenPreProcessor#renewing}), to replace an access token that expired while the message was
 *       waiting.</li>
 * </ul>
 *
 * <p>The values are sent as bytes (UTF-8) and not as a {@code String}: a JWT is usually longer than 1024
 * characters, and the RabbitMQ client does not hand a longer string header back as a {@code String} to the consumer.
 * A byte array header is never truncated nor converted.
 *
 * <p>Usage: {@code rabbitTemplate.convertAndSend(exchange, routingKey, payload, new BearerTokenPostProcessor(tokens))}
 */
@AllArgsConstructor
public class BearerTokenPostProcessor implements MessagePostProcessor {

    public static final String AUTHORIZATION_HEADER = "Authorization";
    public static final String REFRESH_TOKEN_HEADER = "X-Refresh-Token";
    public static final String BEARER_PREFIX = "Bearer ";

    @NonNull
    private final String token;

    /** {@code null} when the message has no refresh token. */
    private final String refreshToken;

    /** Access token only (no refresh token in the message). */
    public BearerTokenPostProcessor(String token) {
        this(token, null);
    }

    public BearerTokenPostProcessor(ServiceTokens tokens) {
        this(tokens.accessToken(), tokens.refreshToken());
    }

    @Override
    public Message postProcessMessage(Message message) throws AmqpException {
        message.getMessageProperties().setHeader(AUTHORIZATION_HEADER,
                (BEARER_PREFIX + token).getBytes(StandardCharsets.UTF_8));
        if (refreshToken == null) {
            // A replayed message must not keep the refresh token that was just replaced.
            message.getMessageProperties().getHeaders().remove(REFRESH_TOKEN_HEADER);
        } else {
            message.getMessageProperties().setHeader(REFRESH_TOKEN_HEADER, refreshToken.getBytes(StandardCharsets.UTF_8));
        }
        return message;
    }
}
