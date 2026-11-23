package ci.architectjuniors.kobapay.userwallet.wallet.messaging;

import java.util.List;

import org.springframework.amqp.AmqpRejectAndDontRequeueException;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.BadJwtException;
import org.springframework.stereotype.Component;

import ci.architectjuniors.kobapay.common.event.WalletMovementCommand;
import ci.architectjuniors.kobapay.common.event.WalletMovementResult;
import ci.architectjuniors.kobapay.common.security.ServiceToken;
import ci.architectjuniors.kobapay.common.security.ServiceTokenValidator;
import ci.architectjuniors.kobapay.userwallet.configuration.RabbitMqConfiguration;
import ci.architectjuniors.kobapay.userwallet.service.keycloak.MessagingTokenClient;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

/**
 * Entry point of the wallet movement commands. The service token proves WHO
 * sent the command and what it is
 * allowed to do; it does not sign the body. What is read from the body is
 * therefore checked again downstream
 * (amount in {@code WalletServiceImpl}, idempotency by reference).
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class WalletMovementListener {

    private final WalletMovementProcessor processor;
    private final RabbitTemplate rabbitTemplate;
    private final ServiceTokenValidator serviceTokenValidator;
    private final MessagingTokenClient messagingTokenClient;

    @RabbitListener(queues = RabbitMqConfiguration.MOVEMENT_COMMAND_QUEUE)
    public void handle(WalletMovementCommand command) {
        // 1. Inter-service authentication: signature, issuer, audience, authorized
        // party and expiry
        ServiceToken token = authenticate(command);
        if (command.reference() == null || command.direction() == null) {
            // Such a command can never succeed: drop it instead of requeueing it forever
            throw reject("malformed command", command);
        }

        // 2. Apply the movement; the scopes are checked by @PreAuthorize in the
        // processor
        WalletMovementResult result = executeAs(token, command);

        log.info("Movement {} processed: {}", command.reference(),
                result.succeeded() ? "SUCCESS" : result.failureCode());
        rabbitTemplate.convertAndSend(
                RabbitMqConfiguration.EXCHANGE,
                RabbitMqConfiguration.MOVEMENT_RESULT_ROUTING_KEY,
                result.withServiceToken(messagingTokenClient.serviceToken()));
    }

    /**
     * Runs the movement with the scopes of the service token as {@code SCOPE_xxx}
     * authorities, the same naming
     * as the HTTP routes. A missing scope drops the command instead of requeueing
     * it.
     */
    private WalletMovementResult executeAs(ServiceToken token, WalletMovementCommand command) {
        List<SimpleGrantedAuthority> authorities = token.scopes().stream()
                .map(scope -> new SimpleGrantedAuthority("SCOPE_" + scope))
                .toList();
        SecurityContext context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(
                UsernamePasswordAuthenticationToken.authenticated("service-token", null, authorities));
        SecurityContextHolder.setContext(context);
        try {
            return switch (command.direction()) {
                case CREDIT -> processor.credit(command);
                case DEBIT -> processor.debit(command);
                case RESOLVE -> processor.resolve(command);
            };
        } catch (AccessDeniedException denied) {
            throw reject("missing scope", command);
        } finally {
            // The listener thread is reused: never leave this context for the next message
            SecurityContextHolder.clearContext();
        }
    }

    /**
     * Validates the service token of the command. An invalid or missing token is
     * dropped, not requeued: a forged
     * message must not loop forever. A failure to reach Keycloak (keys not
     * downloaded yet) is not a bad token, so it
     * propagates and the command is redelivered.
     */
    private ServiceToken authenticate(WalletMovementCommand command) {
        String serviceToken = command.serviceToken();
        if (serviceToken == null || serviceToken.isBlank()) {
            throw reject("no service token", command);
        }
        try {
            return serviceTokenValidator.validate(serviceToken);
        } catch (BadJwtException invalid) {
            throw reject("invalid service token (" + invalid.getMessage() + ")", command);
        }
    }

    private static AmqpRejectAndDontRequeueException reject(String reason, WalletMovementCommand command) {
        log.error("Movement {} rejected: {}", command.reference(), reason);
        return new AmqpRejectAndDontRequeueException("Movement command rejected: " + reason);
    }
}