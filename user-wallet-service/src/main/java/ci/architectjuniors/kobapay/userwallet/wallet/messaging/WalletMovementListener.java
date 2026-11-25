package ci.architectjuniors.kobapay.userwallet.wallet.messaging;

import java.util.Map;

import org.springframework.amqp.AmqpRejectAndDontRequeueException;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.messaging.handler.annotation.Headers;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.AuthenticationServiceException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.AuthenticationException;
import org.springframework.stereotype.Component;

import ci.architectjuniors.kobapay.common.event.WalletMovementCommand;
import ci.architectjuniors.kobapay.common.event.WalletMovementResult;
import ci.architectjuniors.kobapay.common.messaging.BearerTokenPostProcessor;
import ci.architectjuniors.kobapay.common.messaging.MessagingTopology;
import ci.architectjuniors.kobapay.common.security.MessageAuthenticator;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

/**
 * Entry point of the wallet movement commands.
 *
 * <p>The sender is authenticated first: the JWT of the {@code Authorization} header is validated by Spring Security
 * (OAuth2 resource server), which proves WHO sent the command and what it is allowed to do. It does not sign the
 * body, so what is read from the body is checked again downstream (amount in {@code WalletServiceImpl}, idempotency
 * by reference). The scopes are then checked by {@code @PreAuthorize} in {@link WalletMovementProcessor}.
 *
 * <p>A rejected message is not requeued: RabbitMQ moves it to the dead letter queue of the command queue.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class WalletMovementListener {

    private final WalletMovementProcessor processor;
    private final MessageAuthenticator messageAuthenticator;
    private final WalletMovementResultPublisher resultPublisher;

    @RabbitListener(queues = MessagingTopology.MOVEMENT_COMMAND_QUEUE)
    public void handle(WalletMovementCommand command, @Headers Map<String, Object> headers) {
        // Read from the headers map: an Object parameter with @Header would match the AMQP Message in providedArgs.
        Object authorization = headers.get(BearerTokenPostProcessor.AUTHORIZATION_HEADER);
        // 1. Inter-service authentication: signature, issuer, audience, authorized party and expiry
        Authentication sender = authenticate(authorization, command);
        if (command.reference() == null || command.direction() == null) {
            // Such a command can never succeed: drop it instead of requeueing it forever
            throw reject("malformed command", command);
        }

        // 2. Apply the movement as the authenticated sender
        WalletMovementResult result = execute(sender, command);
        log.info("Movement {} processed: {}", command.reference(),
                result.succeeded() ? "SUCCESS" : result.failureCode());

        // 3. Answer to the sender
        resultPublisher.publish(result);
    }

    /**
     * Runs the movement with the scopes of the token as {@code SCOPE_xxx} authorities, the same naming as the HTTP
     * routes. A missing scope drops the command instead of requeueing it.
     */
    private WalletMovementResult execute(Authentication sender, WalletMovementCommand command) {
        try {
            return MessageAuthenticator.callAs(sender, () -> switch (command.direction()) {
                case CREDIT -> processor.credit(command);
                case DEBIT -> processor.debit(command);
                case RESOLVE -> processor.resolve(command);
            });
        } catch (AccessDeniedException denied) {
            throw reject("missing scope", command);
        }
    }

    /**
     * An invalid or missing token is not requeued: a forged message must not loop forever. A failure to check the
     * token (Keycloak keys not downloadable) is not a bad token, so it propagates and the command is redelivered.
     */
    private Authentication authenticate(Object authorization, WalletMovementCommand command) {
        try {
            return messageAuthenticator.authenticate(authorization);
        } catch (AuthenticationServiceException unavailable) {
            throw unavailable;
        } catch (AuthenticationException invalid) {
            throw reject("invalid or missing token (" + invalid.getMessage() + ")", command);
        }
    }

    private static AmqpRejectAndDontRequeueException reject(String reason, WalletMovementCommand command) {
        log.error("Movement {} rejected: {}", command.reference(), reason);
        return new AmqpRejectAndDontRequeueException("Movement command rejected: " + reason);
    }
}
