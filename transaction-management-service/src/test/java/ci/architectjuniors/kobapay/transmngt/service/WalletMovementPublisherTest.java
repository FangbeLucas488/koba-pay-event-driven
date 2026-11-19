package ci.architectjuniors.kobapay.transmngt.service;

import ci.architectjuniors.kobapay.common.event.WalletMovementCommand;
import ci.architectjuniors.kobapay.common.event.WalletMovementDirection;
import ci.architectjuniors.kobapay.transmngt.configuration.RabbitMqConfiguration;
import ci.architectjuniors.kobapay.transmngt.model.entity.TransactionEntity;
import ci.architectjuniors.kobapay.transmngt.model.entity.TransactionStatus;
import ci.architectjuniors.kobapay.transmngt.model.entity.TransactionType;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.rabbit.core.RabbitTemplate;

import java.math.BigDecimal;
import java.util.UUID;

import static org.mockito.Mockito.*;

class WalletMovementPublisherTest {

    private final RabbitTemplate rabbitTemplate = mock(RabbitTemplate.class);
    private final WalletMovementPublisher publisher = new WalletMovementPublisher(rabbitTemplate);

    @Test
    void publishesMovementWithTheTransactionReferenceAsIdempotencyKey() {
        UUID reference = UUID.randomUUID();
        TransactionEntity transaction = new TransactionEntity();
        transaction.setReference(reference);
        transaction.setWalletId(9L);
        transaction.setType(TransactionType.WITHDRAWAL);
        transaction.setStatus(TransactionStatus.PENDING);
        transaction.setAmount(new BigDecimal("2400"));

        publisher.publish(transaction);

        verify(rabbitTemplate).convertAndSend(
                RabbitMqConfiguration.EXCHANGE,
                RabbitMqConfiguration.MOVEMENT_COMMAND_ROUTING_KEY,
                new WalletMovementCommand(
                        reference, 9L, null, WalletMovementDirection.DEBIT,
                        new BigDecimal("2400"), null));
    }

    @Test
    void publishesTransferResolutionByUserAndRecipientPhone() {
        UUID reference = UUID.randomUUID();
        UUID transferReference = UUID.randomUUID();
        TransactionEntity transaction = new TransactionEntity();
        transaction.setReference(reference);
        transaction.setUserId(70L);
        transaction.setTransferReference(transferReference);
        transaction.setCounterpartyPhoneNumber("0712345678");
        transaction.setType(TransactionType.WITHDRAWAL);
        transaction.setAmount(new BigDecimal("2400"));

        publisher.publishTransferResolution(transaction);

        verify(rabbitTemplate).convertAndSend(
                RabbitMqConfiguration.EXCHANGE,
                RabbitMqConfiguration.MOVEMENT_COMMAND_ROUTING_KEY,
                new WalletMovementCommand(reference, null, 70L,
                        WalletMovementDirection.RESOLVE, new BigDecimal("2400"), "0712345678"));
    }
}
