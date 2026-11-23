package ci.architectjuniors.kobapay.transmngt.service;

import ci.architectjuniors.kobapay.common.event.WalletMovementCommand;
import ci.architectjuniors.kobapay.common.event.WalletMovementDirection;
import ci.architectjuniors.kobapay.transmngt.configuration.properties.MessagingProperties;
import ci.architectjuniors.kobapay.transmngt.configuration.RabbitMqConfiguration;
import ci.architectjuniors.kobapay.transmngt.model.entity.TransactionEntity;
import ci.architectjuniors.kobapay.transmngt.model.entity.TransactionType;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.stereotype.Component;

@Slf4j
@Component
@RequiredArgsConstructor
public class WalletMovementPublisher {

    private final RabbitTemplate rabbitTemplate;
    private final ServiceTokenClient serviceTokenClient;
    private final ConfirmedCommandSender commandSender;
    private final MessagingProperties properties;

    public void publish(TransactionEntity transaction) {
        WalletMovementDirection direction = switch (transaction.getType()) {
            case DEPOSIT -> WalletMovementDirection.CREDIT;
            case WITHDRAWAL -> WalletMovementDirection.DEBIT;
        };
        send(transaction, direction);
    }

    public void publishTransferResolution(TransactionEntity transaction) {
        send(transaction, WalletMovementDirection.RESOLVE);
    }

    private void send(TransactionEntity transaction, WalletMovementDirection direction) {
        WalletMovementCommand command = new WalletMovementCommand(
                transaction.getReference(),
                transaction.getWalletId(),
                transaction.getUserId(),
                direction,
                transaction.getAmount(),
                transferRecipientPhone(transaction, direction));
        if (!publishWithRetry(command)) {
            parkInDeadLetterQueue(command);
        }
    }

    /**
     * Tries up to {@code maxAttempts} times to get the command accepted by the main
     * queue.
     */
    private boolean publishWithRetry(WalletMovementCommand command) {
        WalletMovementCommand signed = command.withServiceToken(serviceTokenClient.serviceToken());
        for (int attempt = 1; attempt <= properties.maxAttempts(); attempt++) {
            if (commandSender.trySend(signed)) {
                return true;
            }
            log.warn("Command {} refused by the main queue (attempt {}/{})",
                    command.reference(), attempt, properties.maxAttempts());
            if (attempt < properties.maxAttempts() && !pauseBeforeNextAttempt()) {
                return false;
            }
        }
        return false;
    }

    private boolean pauseBeforeNextAttempt() {
        try {
            Thread.sleep(properties.retryDelay().toMillis());
            return true;
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            return false;
        }
    }

    /**
     * The main queue stayed saturated: the command waits in the dead letter queue
     * until
     * {@link WalletCommandDeadLetterReplayer} can put it back. It is parked WITHOUT
     * its service token (a fresh
     * one is issued at replay time, the old one would be expired by then).
     */
    private void parkInDeadLetterQueue(WalletMovementCommand command) {
        rabbitTemplate.convertAndSend(RabbitMqConfiguration.MOVEMENT_COMMAND_DEAD_LETTER_QUEUE, command);
        log.error("Command {} moved to the dead letter queue after {} refused attempts",
                command.reference(), properties.maxAttempts());
    }

    private static String transferRecipientPhone(TransactionEntity transaction, WalletMovementDirection direction) {
        if (direction != WalletMovementDirection.RESOLVE
                || transaction.getType() != TransactionType.WITHDRAWAL
                || transaction.getTransferReference() == null
                || transaction.getReversalOfTransferReference() != null) {
            return null;
        }
        return transaction.getCounterpartyPhoneNumber();
    }
}