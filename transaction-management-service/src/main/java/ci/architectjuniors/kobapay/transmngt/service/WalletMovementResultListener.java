package ci.architectjuniors.kobapay.transmngt.service;

import org.springframework.amqp.AmqpRejectAndDontRequeueException;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.stereotype.Component;

import ci.architectjuniors.kobapay.common.event.WalletMovementResult;
import ci.architectjuniors.kobapay.common.messaging.MessagingTopology;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

/**
 * Entry point of the wallet movement results sent by user-wallet-service.
 *
 * <p>The sender is already authenticated when this method runs: {@code BearerTokenPreProcessor} (registered on the
 * listener container, see {@code RabbitMqConfiguration}) validated the JWT of the {@code Authorization} header and
 * the {@code result:publish} scope, and put the authentication in the {@code SecurityContext}.
 *
 * <p>A rejected message is not requeued: the result queue has no dead letter exchange, so RabbitMQ drops it. The
 * rejection is logged at ERROR level.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class WalletMovementResultListener {

    private final WalletMovementResultHandler resultHandler;

    @RabbitListener(queues = MessagingTopology.MOVEMENT_RESULT_QUEUE)
    public void handle(WalletMovementResult result) {
        if (result.reference() == null) {
            log.error("Movement result rejected: malformed result");
            throw new AmqpRejectAndDontRequeueException("Movement result rejected: malformed result");
        }
        resultHandler.handle(result);
    }
}
