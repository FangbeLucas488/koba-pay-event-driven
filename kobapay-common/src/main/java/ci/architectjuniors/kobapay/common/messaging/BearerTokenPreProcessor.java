package ci.architectjuniors.kobapay.common.messaging;

import java.util.Set;

import org.aopalliance.intercept.MethodInterceptor;
import org.aopalliance.intercept.MethodInvocation;
import org.springframework.amqp.AmqpRejectAndDontRequeueException;
import org.springframework.amqp.core.Message;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.AuthenticationServiceException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;

import ci.architectjuniors.kobapay.common.security.MessageAuthenticator;
import lombok.extern.slf4j.Slf4j;

/**
 * Consumer side of {@link BearerTokenPostProcessor}: authenticates a message BEFORE any listener code runs.
 *
 * <p>It is registered in the {@code adviceChain} of the listener container factory, so it wraps every listener call:
 * <ol>
 *   <li>reads the {@code Authorization: Bearer ...} header;</li>
 *   <li>validates the JWT with OAuth2 (signature, issuer, audience, authorized party, expiry with the queue grace
 *       period) through {@link MessageAuthenticator};</li>
 *   <li>checks that the token holds the scopes the queue requires;</li>
 *   <li>puts the authentication in the {@code SecurityContext} for the time of the listener call (so that
 *       {@code @PreAuthorize} on the business beans works exactly like on an HTTP route), then always clears it.</li>
 * </ol>
 * The listener itself therefore contains no token handling at all.
 *
 * <p>Outcomes:
 * <ul>
 *   <li>missing/invalid token or missing scope: the message is rejected WITHOUT requeue (a forged message must not
 *       loop forever) and the rejection is logged at ERROR level;</li>
 *   <li>token impossible to check (Keycloak keys not downloadable): the exception propagates and the message is
 *       redelivered, because it is not the sender's fault;</li>
 *   <li>{@link AccessDeniedException} raised by a {@code @PreAuthorize} deeper in the business code (finer scope,
 *       e.g. {@code wallet:debit}): rejected without requeue as well.</li>
 * </ul>
 */
@Slf4j
public class BearerTokenPreProcessor implements MethodInterceptor {

    private static final String SCOPE_AUTHORITY_PREFIX = "SCOPE_";

    private final MessageAuthenticator authenticator;
    private final Set<String> requiredScopes;

    /**
     * @param authenticator  validates the JWT of the message
     * @param requiredScopes scopes (without the {@code SCOPE_} prefix) that EVERY message of the queue must carry
     */
    public BearerTokenPreProcessor(MessageAuthenticator authenticator, String... requiredScopes) {
        this.authenticator = authenticator;
        this.requiredScopes = Set.of(requiredScopes);
    }

    @Override
    public Object invoke(MethodInvocation invocation) throws Throwable {
        Message message = findMessage(invocation.getArguments());
        Authentication sender = authenticate(message);
        requireScopes(sender, message);

        SecurityContext context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(sender);
        SecurityContextHolder.setContext(context);
        try {
            return invocation.proceed();
        } catch (Throwable failure) {
            if (isCausedByAccessDenied(failure)) {
                throw reject("missing scope", message);
            }
            throw failure;
        } finally {
            // The listener thread is reused: never leave this context for the next message.
            SecurityContextHolder.clearContext();
        }
    }

    private Authentication authenticate(Message message) {
        Object authorization = message.getMessageProperties().getHeader(BearerTokenPostProcessor.AUTHORIZATION_HEADER);
        try {
            return authenticator.authenticate(authorization);
        } catch (AuthenticationServiceException unavailable) {
            throw unavailable;
        } catch (AuthenticationException invalid) {
            throw reject("invalid or missing token (" + invalid.getMessage() + ")", message);
        }
    }

    private void requireScopes(Authentication sender, Message message) {
        Set<String> granted = sender.getAuthorities().stream()
                .map(GrantedAuthority::getAuthority)
                .collect(java.util.stream.Collectors.toSet());
        for (String scope : requiredScopes) {
            if (!granted.contains(SCOPE_AUTHORITY_PREFIX + scope)) {
                throw reject("missing scope " + scope, message);
            }
        }
    }

    /** The container calls the listener as {@code onMessage(Message, Channel)}: the AMQP message is one argument. */
    private static Message findMessage(Object[] arguments) {
        for (Object argument : arguments) {
            if (argument instanceof Message message) {
                return message;
            }
        }
        throw new IllegalStateException("BearerTokenPreProcessor must be applied to a RabbitMQ message listener");
    }

    private static boolean isCausedByAccessDenied(Throwable failure) {
        for (Throwable cause = failure; cause != null; cause = cause.getCause() == cause ? null : cause.getCause()) {
            if (cause instanceof AccessDeniedException) {
                return true;
            }
        }
        return false;
    }

    private static AmqpRejectAndDontRequeueException reject(String reason, Message message) {
        log.error("Message {} (routing key {}) rejected: {}", message.getMessageProperties().getMessageId(),
                message.getMessageProperties().getReceivedRoutingKey(), reason);
        return new AmqpRejectAndDontRequeueException("Message rejected: " + reason);
    }
}
