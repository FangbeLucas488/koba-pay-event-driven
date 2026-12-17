package ci.architectjuniors.kobapay.common.messaging;

import org.springframework.amqp.AmqpException;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessagePostProcessor;

import ci.architectjuniors.kobapay.common.security.CurrentUser;
import ci.architectjuniors.kobapay.common.security.MessageOrigin;

/**
 * Copies the identity of the end user into the {@code X-User-Id} header of an outgoing message, so that the consumer
 * can fill its audit columns ({@code @CreatedBy}, {@code @LastModifiedBy}) with the person who started the flow.
 *
 * <p>It must be created on the thread that holds the {@code SecurityContext} (the HTTP request thread, or the listener
 * thread of the previous step): the identity is read at creation time, not when the message is converted.
 *
 * <p>The header is not signed. It is trustworthy only because the consumer first authenticates the sender through the
 * JWT of the {@code Authorization} header (see {@link BearerTokenPostProcessor}).
 */
public class UserIdentityPostProcessor implements MessagePostProcessor {

    /** {@code null} when nobody is behind the message (the system sends it). */
    private final String userId;

    private UserIdentityPostProcessor(String userId) {
        this.userId = userId;
    }

    /**
     * Identity of the current thread, followed by the given post-processor (e.g. the one adding the tokens).
     *
     * @param other applied first
     */
    public static MessagePostProcessor currentUserAnd(MessagePostProcessor other) {
        UserIdentityPostProcessor identity = new UserIdentityPostProcessor(CurrentUser.id().orElse(null));
        return message -> identity.postProcessMessage(other.postProcessMessage(message));
    }

    @Override
    public Message postProcessMessage(Message message) throws AmqpException {
        if (userId == null) {
            // A replayed message must not keep the identity of an earlier sender.
            message.getMessageProperties().getHeaders().remove(MessageOrigin.HEADER);
        } else {
            message.getMessageProperties().setHeader(MessageOrigin.HEADER, userId);
        }
        return message;
    }
}
