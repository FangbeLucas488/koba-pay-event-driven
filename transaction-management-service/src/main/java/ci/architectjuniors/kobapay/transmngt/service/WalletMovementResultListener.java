package ci.architectjuniors.kobapay.transmngt.service;

import org.springframework.amqp.AmqpRejectAndDontRequeueException;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.security.oauth2.jwt.BadJwtException;
import org.springframework.stereotype.Component;

import ci.architectjuniors.kobapay.common.event.WalletMovementResult;
import ci.architectjuniors.kobapay.common.security.ServiceToken;
import ci.architectjuniors.kobapay.common.security.ServiceTokenValidator;
import ci.architectjuniors.kobapay.transmngt.configuration.RabbitMqConfiguration;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

@Slf4j
@Component
@RequiredArgsConstructor
public class WalletMovementResultListener {

    private static final String REQUIRED_SCOPE = "result:publish";

    private final WalletMovementResultHandler resultHandler;
    private final ServiceTokenValidator serviceTokenValidator;

    @RabbitListener(queues = RabbitMqConfiguration.MOVEMENT_RESULT_QUEUE)
    public void handle(WalletMovementResult result) {
        // Authenticate the sender before any transaction status is changed
        ServiceToken token = authenticate(result);
        if (!token.hasScope(REQUIRED_SCOPE)) {
            throw reject("missing scope " + REQUIRED_SCOPE, result);
        }
        if (result.reference() == null) {
            throw reject("malformed result", result);
        }
        resultHandler.handle(result);
    }

    /**
     * An invalid or missing token is dropped, not requeued: a forged message must
     * not loop forever. A failure to
     * reach Keycloak (keys not downloaded yet) is not a bad token, so it propagates
     * and the result is redelivered.
     */
    private ServiceToken authenticate(WalletMovementResult result) {
        String serviceToken = result.serviceToken();
        if (serviceToken == null || serviceToken.isBlank()) {
            throw reject("no service token", result);
        }
        try {
            return serviceTokenValidator.validate(serviceToken);
        } catch (BadJwtException invalid) {
            throw reject("invalid service token (" + invalid.getMessage() + ")", result);
        }
    }

    private static AmqpRejectAndDontRequeueException reject(String reason, WalletMovementResult result) {
        log.error("Movement result {} rejected: {}", result.reference(), reason);
        return new AmqpRejectAndDontRequeueException("Movement result rejected: " + reason);
    }
}
