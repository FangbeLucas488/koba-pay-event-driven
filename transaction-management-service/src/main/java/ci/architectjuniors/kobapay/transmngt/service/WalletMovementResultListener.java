package ci.architectjuniors.kobapay.transmngt.service;

import java.util.Map;

import org.springframework.amqp.AmqpRejectAndDontRequeueException;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.messaging.handler.annotation.Headers;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.AuthenticationServiceException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.AuthenticationException;
import org.springframework.stereotype.Component;

import ci.architectjuniors.kobapay.common.event.WalletMovementResult;
import ci.architectjuniors.kobapay.common.messaging.BearerTokenPostProcessor;
import ci.architectjuniors.kobapay.common.messaging.MessagingTopology;
import ci.architectjuniors.kobapay.common.security.MessageAuthenticator;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

/**
 * Entry point of the wallet movement results sent by user-wallet-service.
 *
 * <p>The sender is authenticated first: the JWT of the {@code Authorization} header is validated by Spring Security
 * (OAuth2 resource server). The scope required to change a transaction is then checked by {@code @PreAuthorize} on
 * {@link WalletMovementResultHandler#handle}.
 *
 * <p>A rejected message is not requeued: RabbitMQ moves it to the dead letter queue of the result queue.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class WalletMovementResultListener {

    private final WalletMovementResultHandler resultHandler;
    private final MessageAuthenticator messageAuthenticator;

    @RabbitListener(queues = MessagingTopology.MOVEMENT_RESULT_QUEUE)
    public void handle(WalletMovementResult result, @Headers Map<String, Object> headers) {
        // Read from the headers map: an Object parameter with @Header would match the AMQP Message in providedArgs.
        Object authorization = headers.get(BearerTokenPostProcessor.AUTHORIZATION_HEADER);
        Authentication sender = authenticate(authorization, result);
        if (result.reference() == null) {
            throw reject("malformed result", result);
        }
        try {
            MessageAuthenticator.runAs(sender, () -> resultHandler.handle(result));
        } catch (AccessDeniedException denied) {
            throw reject("missing scope", result);
        }
    }

    /**
     * An invalid or missing token is not requeued: a forged message must not loop forever. A failure to check the
     * token (Keycloak keys not downloadable) is not a bad token, so it propagates and the result is redelivered.
     */
    private Authentication authenticate(Object authorization, WalletMovementResult result) {
        try {
            return messageAuthenticator.authenticate(authorization);
        } catch (AuthenticationServiceException unavailable) {
            throw unavailable;
        } catch (AuthenticationException invalid) {
            throw reject("invalid or missing token (" + invalid.getMessage() + ")", result);
        }
    }

    private static AmqpRejectAndDontRequeueException reject(String reason, WalletMovementResult result) {
        log.error("Movement result {} rejected: {}", result.reference(), reason);
        return new AmqpRejectAndDontRequeueException("Movement result rejected: " + reason);
    }
}
