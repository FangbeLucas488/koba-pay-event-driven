package ci.architectjuniors.kobapay.transmngt.service;

import ci.architectjuniors.kobapay.common.event.WalletMovementCommand;
import ci.architectjuniors.kobapay.common.event.WalletMovementDirection;
import ci.architectjuniors.kobapay.transmngt.configuration.RabbitMqConfiguration;
import ci.architectjuniors.kobapay.transmngt.model.entity.TransactionEntity;
import lombok.RequiredArgsConstructor;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
public class WalletMovementPublisher {

    private final RabbitTemplate rabbitTemplate;

    public void publish(TransactionEntity transaction) {
        WalletMovementDirection direction = switch (transaction.getType()) {
            case DEPOSIT -> WalletMovementDirection.CREDIT;
            case WITHDRAWAL -> WalletMovementDirection.DEBIT;
        };
        rabbitTemplate.convertAndSend(
                RabbitMqConfiguration.EXCHANGE,
                RabbitMqConfiguration.MOVEMENT_COMMAND_ROUTING_KEY,
                new WalletMovementCommand(
                        transaction.getReference(),
                        transaction.getWalletId(),
                        direction,
                        transaction.getAmount()));
    }
}
