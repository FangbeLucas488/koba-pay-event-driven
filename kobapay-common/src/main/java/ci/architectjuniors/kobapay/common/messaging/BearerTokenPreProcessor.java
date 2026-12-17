package ci.architectjuniors.kobapay.common.messaging;

import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

import org.aopalliance.intercept.MethodInterceptor;
import org.aopalliance.intercept.MethodInvocation;
import org.springframework.amqp.AmqpRejectAndDontRequeueException;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageProperties;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.AbstractAuthenticationToken;
import org.springframework.security.authentication.AuthenticationServiceException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;

import ci.architectjuniors.kobapay.common.security.MessageAuthenticator;
import ci.architectjuniors.kobapay.common.security.MessageOrigin;
import ci.architectjuniors.kobapay.common.security.ServiceTokenProvider;
import ci.architectjuniors.kobapay.common.security.ServiceTokens;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.extern.slf4j.Slf4j;

/**
 * Everything about the token of a message happens here, BEFORE any listener (or any other code) handles it. It is an
 * advice: registered in the {@code adviceChain} of a listener container, or wrapped around any {@code MessageListener}.
 *
 * <p>For each message:
 * <ol>
 *   <li>reads {@code Authorization: Bearer ...} and validates the JWT with OAuth2 (signature, issuer, audience,
 *       authorized party, expiry with the queue grace period) through {@link MessageAuthenticator};</li>
 *   <li>if the token is genuine but expired for longer than the queue grace period:
 *       <ul>
 *         <li><b>renewing</b> pre-processor ({@link #renewing}): asks {@link ServiceTokenProvider} for new tokens,
 *             writes them in the message, and carries on;</li>
 *         <li>other pre-processor: the message is rejected without requeue, so that RabbitMQ dead-letters it. The
 *             sender will renew its tokens when it puts it back (see below);</li>
 *       </ul></li>
 *   <li>checks that the token holds the scopes the queue requires;</li>
 *   <li>puts the authentication in the {@code SecurityContext} for the time of the call (so that
 *       {@code @PreAuthorize} on the business beans works exactly like on an HTTP route), then always clears it.
 *       The end user announced in the {@code X-User-Id} header is recorded as {@link MessageOrigin} in the
 *       authentication details, for the audit columns (see {@code CurrentUser}).</li>
 * </ol>
 *
 * <p>Why two kinds: Keycloak binds a refresh token to the client that obtained it, so only the SENDER of a message can
 * renew its tokens. The consumer therefore uses the plain pre-processor (it cannot renew, it dead-letters), and the
 * sender puts a renewing one in front of the retry that moves its dead letter queue back to the main queue.
 *
 * <p>Outcomes:
 * <ul>
 *   <li>forged, malformed or missing token, missing scope: the message is DISCARDED (acknowledged, never handled) and
 *       logged at ERROR level. It must not be dead-lettered, otherwise the retry would bring it back forever;</li>
 *   <li>token impossible to check or to renew (Keycloak unreachable): the exception propagates and the message is not
 *       lost (dead-lettered by the container, or left in its dead letter queue by the retry);</li>
 *   <li>{@link AccessDeniedException} raised by a {@code @PreAuthorize} deeper in the business code (finer scope,
 *       e.g. {@code wallet:debit}): discarded as well.</li>
 * </ul>
 */
@Slf4j
@AllArgsConstructor(access = AccessLevel.PRIVATE)
public class BearerTokenPreProcessor implements MethodInterceptor {

    private static final String SCOPE_AUTHORITY_PREFIX = "SCOPE_";

    private final MessageAuthenticator authenticator;
    /** Renews the tokens of a message that is too old; {@code null} when this pre-processor cannot renew them. */
    private final ServiceTokenProvider tokenProvider;
    private final Set<String> requiredScopes;

    /**
     * Pre-processor of a consumer: it cannot renew tokens, a message that is too old is dead-lettered.
     *
     * @param authenticator  validates the JWT of the message
     * @param requiredScopes scopes (without the {@code SCOPE_} prefix) that EVERY message of the queue must carry
     */
    public BearerTokenPreProcessor(MessageAuthenticator authenticator, String... requiredScopes) {
        this(authenticator, null, Set.of(requiredScopes));
    }

    /**
     * Pre-processor of a sender, for the messages it published itself: a token that is too old is replaced.
     *
     * @param authenticator validates the tokens this service obtained from Keycloak
     * @param tokenProvider source of the new tokens
     */
    public static BearerTokenPreProcessor renewing(MessageAuthenticator authenticator,
                                                   ServiceTokenProvider tokenProvider) {
        return new BearerTokenPreProcessor(authenticator, Objects.requireNonNull(tokenProvider), Set.of());
    }

    @Override
    public Object invoke(MethodInvocation invocation) throws Throwable {
        Message message = findMessage(invocation.getArguments());

        Optional<Authentication> sender = authenticate(message);
        if (sender.isEmpty()) {
            return null;
        }
        Optional<String> missingScope = findMissingScope(sender.get());
        if (missingScope.isPresent()) {
            return discard("missing scope " + missingScope.get(), message);
        }
        return proceedAs(sender.get(), invocation, message);
    }

    /** @return the authenticated sender, or empty when the message was discarded */
    private Optional<Authentication> authenticate(Message message) {
        Object authorization = message.getMessageProperties().getHeader(BearerTokenPostProcessor.AUTHORIZATION_HEADER);
        try {
            return Optional.of(authenticator.authenticate(authorization));
        } catch (AuthenticationServiceException unavailable) {
            throw unavailable;
        } catch (AuthenticationException notAccepted) {
            return handleNotAccepted(message, authorization, notAccepted);
        }
    }

    /** The token was not accepted: it is either genuine but too old, or not genuine at all. */
    private Optional<Authentication> handleNotAccepted(Message message, Object authorization,
                                                       AuthenticationException notAccepted) {
        try {
            authenticator.authenticateIgnoringExpiry(authorization);
        } catch (AuthenticationServiceException unavailable) {
            throw unavailable;
        } catch (AuthenticationException forged) {
            discard("invalid or missing token (" + forged.getMessage() + ")", message);
            return Optional.empty();
        }
        if (tokenProvider == null) {
            throw rejectWithoutRequeue("token expired for longer than the queue grace period", message);
        }
        return Optional.of(renewTokens(message));
    }

    private Authentication renewTokens(Message message) {
        MessageProperties properties = message.getMessageProperties();
        Object refreshHeader = properties.getHeader(BearerTokenPostProcessor.REFRESH_TOKEN_HEADER);
        ServiceTokens renewed = tokenProvider.renewTokens(
                refreshHeader == null ? null : MessageAuthenticator.asText(refreshHeader));
        new BearerTokenPostProcessor(renewed).postProcessMessage(message);
        log.info("Tokens of message {} (queue {}) renewed", properties.getMessageId(), properties.getConsumerQueue());
        try {
            return authenticator.authenticate(properties.getHeader(BearerTokenPostProcessor.AUTHORIZATION_HEADER));
        } catch (AuthenticationException notAccepted) {
            // The token comes from Keycloak: refusing it is a configuration problem, not a reason to lose the message.
            throw new AuthenticationServiceException("A renewed token was not accepted: " + notAccepted.getMessage(),
                    notAccepted);
        }
    }

    private Optional<String> findMissingScope(Authentication sender) {
        Set<String> granted = sender.getAuthorities().stream()
                .map(GrantedAuthority::getAuthority)
                .collect(Collectors.toSet());
        return requiredScopes.stream()
                .filter(scope -> !granted.contains(SCOPE_AUTHORITY_PREFIX + scope))
                .findFirst();
    }

    private Object proceedAs(Authentication sender, MethodInvocation invocation, Message message) throws Throwable {
        attachOriginUser(sender, message);
        SecurityContext context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(sender);
        SecurityContextHolder.setContext(context);
        try {
            return invocation.proceed();
        } catch (Throwable failure) {
            if (isCausedByAccessDenied(failure)) {
                return discard("missing scope (access denied by the business code)", message);
            }
            throw failure;
        } finally {
            // The listener thread is reused: never leave this context for the next message.
            SecurityContextHolder.clearContext();
        }
    }

    /**
     * Remembers the end user announced by the sender ({@code X-User-Id}), so that the audit columns of what the
     * listener writes (and the messages it sends next) name that person. The user is only recorded in the
     * authentication details: the authorities, hence the access rights, stay those of the sender.
     */
    private static void attachOriginUser(Authentication sender, Message message) {
        Object header = message.getMessageProperties().getHeader(MessageOrigin.HEADER);
        if (header == null || !(sender instanceof AbstractAuthenticationToken token)) {
            return;
        }
        String userId = MessageAuthenticator.asText(header).trim();
        if (MessageOrigin.isValid(userId)) {
            token.setDetails(new MessageOrigin(userId));
        } else {
            log.warn("Message {}: invalid {} header ignored", message.getMessageProperties().getMessageId(),
                    MessageOrigin.HEADER);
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

    /** Skips the message: returning normally without proceeding makes the container acknowledge it. */
    private static Object discard(String reason, Message message) {
        log.error("Message {} (routing key {}) discarded: {}", message.getMessageProperties().getMessageId(),
                message.getMessageProperties().getReceivedRoutingKey(), reason);
        return null;
    }

    private static AmqpRejectAndDontRequeueException rejectWithoutRequeue(String reason, Message message) {
        log.warn("Message {} (routing key {}) rejected, RabbitMQ will dead-letter it: {}",
                message.getMessageProperties().getMessageId(),
                message.getMessageProperties().getReceivedRoutingKey(), reason);
        return new AmqpRejectAndDontRequeueException("Message rejected: " + reason);
    }
}
