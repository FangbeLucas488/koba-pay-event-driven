package ci.architectjuniors.kobapay.userwallet.wallet.messaging;

import org.springframework.amqp.AmqpRejectAndDontRequeueException;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.stereotype.Component;

import ci.architectjuniors.kobapay.common.event.WalletMovementCommand;
import ci.architectjuniors.kobapay.common.event.WalletMovementResult;
import ci.architectjuniors.kobapay.common.messaging.MessagingTopology;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

/**
 * Entry point of the wallet movement commands.
 *
 * <p>The sender is already authenticated when this method runs: {@code BearerTokenPreProcessor} (registered on the
 * listener container, see {@code RabbitMqConfiguration}) validated the JWT of the {@code Authorization} header and
 * the {@code command:publish} scope, and put the authentication in the {@code SecurityContext}. The finer scopes
 * ({@code wallet:credit} / {@code wallet:debit}) are checked by {@code @PreAuthorize} in
 * {@link WalletMovementProcessor}. It does not sign the body, so what is read from the body is checked again
 * downstream (amount in {@code WalletServiceImpl}, idempotency by reference).
 *
 * <p>A rejected message is not requeued: the command queue has no dead letter exchange, so RabbitMQ drops it. The
 * rejection is logged at ERROR level.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class WalletMovementListener {

    private final WalletMovementProcessor processor;
    private final WalletMovementResultPublisher resultPublisher;

    @RabbitListener(queues = MessagingTopology.MOVEMENT_COMMAND_QUEUE)
    public void handle(WalletMovementCommand command) {
        if (command.reference() == null || command.direction() == null) {
            // Such a command can never succeed: drop it instead of requeueing it forever
            log.error("Movement {} rejected: malformed command", command.reference());
            throw new AmqpRejectAndDontRequeueException("Movement command rejected: malformed command");
        }

        // 1. Apply the movement (as the sender authenticated by the pre-processor)
        WalletMovementResult result = switch (command.direction()) {
            case CREDIT -> processor.credit(command);
            case DEBIT -> processor.debit(command);
            case RESOLVE -> processor.resolve(command);
        };
        log.info("Movement {} processed: {}", command.reference(),
                result.succeeded() ? "SUCCESS" : result.failureCode());

        // 2. Answer to the sender
        resultPublisher.publish(result);
    }
}
