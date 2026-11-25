package ci.architectjuniors.kobapay.common.messaging;

import java.nio.charset.StandardCharsets;

import org.springframework.amqp.AmqpException;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessagePostProcessor;

import lombok.NonNull;
import lombok.RequiredArgsConstructor;

/**
 * Puts the inter-service JWT in the {@code Authorization} header of an outgoing message, the same way an HTTP
 * client would. The token is transport metadata: it is never part of the business payload.
 *
 * <p>The value is sent as bytes (UTF-8) and not as a {@code String}: a JWT is usually longer than 1024
 * characters, and the RabbitMQ client does not hand a longer string header back as a {@code String} to the consumer.
 * A byte array header is never truncated nor converted.
 *
 * <p>Usage: {@code rabbitTemplate.convertAndSend(exchange, routingKey, payload, new BearerTokenPostProcessor(jwt))}
 */
@RequiredArgsConstructor
public class BearerTokenPostProcessor implements MessagePostProcessor {

    public static final String AUTHORIZATION_HEADER = "Authorization";
    public static final String BEARER_PREFIX = "Bearer ";

    @NonNull
    private final String token;

    @Override
    public Message postProcessMessage(Message message) throws AmqpException {
        message.getMessageProperties().setHeader(AUTHORIZATION_HEADER,
                (BEARER_PREFIX + token).getBytes(StandardCharsets.UTF_8));
        return message;
    }
}
