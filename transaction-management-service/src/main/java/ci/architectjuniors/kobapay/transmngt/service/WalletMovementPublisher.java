package ci.architectjuniors.kobapay.transmngt.service;

import ci.architectjuniors.kobapay.common.event.WalletMovementCommand;
import ci.architectjuniors.kobapay.common.event.WalletMovementDirection;
import ci.architectjuniors.kobapay.transmngt.configuration.RabbitMqConfiguration;
import ci.architectjuniors.kobapay.transmngt.model.entity.TransactionEntity;
import ci.architectjuniors.kobapay.transmngt.model.entity.TransactionType;
import lombok.RequiredArgsConstructor;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
public class WalletMovementPublisher {

    private final RabbitTemplate rabbitTemplate;
    private final ServiceTokenClient serviceTokenClient;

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

        rabbitTemplate.convertAndSend(
                RabbitMqConfiguration.EXCHANGE,
                RabbitMqConfiguration.MOVEMENT_COMMAND_ROUTING_KEY,
                command.withServiceToken(serviceTokenClient.serviceToken()));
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