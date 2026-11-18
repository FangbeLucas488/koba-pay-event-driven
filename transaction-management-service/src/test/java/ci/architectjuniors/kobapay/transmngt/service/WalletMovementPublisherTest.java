package ci.architectjuniors.kobapay.transmngt.service;

import ci.architectjuniors.kobapay.common.event.WalletMovementCommand;
import ci.architectjuniors.kobapay.common.event.WalletMovementDirection;
import ci.architectjuniors.kobapay.transmngt.configuration.RabbitMqConfiguration;
import ci.architectjuniors.kobapay.transmngt.model.entity.TransactionEntity;
import ci.architectjuniors.kobapay.transmngt.model.entity.TransactionStatus;
import ci.architectjuniors.kobapay.transmngt.model.entity.TransactionType;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageDeliveryMode;
import org.springframework.amqp.core.MessagePostProcessor;
import org.springframework.amqp.core.MessageProperties;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.mockito.ArgumentCaptor;

import java.math.BigDecimal;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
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

        ArgumentCaptor<MessagePostProcessor> processor = ArgumentCaptor.forClass(MessagePostProcessor.class);
        verify(rabbitTemplate).convertAndSend(
                RabbitMqConfiguration.EXCHANGE,
                RabbitMqConfiguration.MOVEMENT_COMMAND_ROUTING_KEY,
                new WalletMovementCommand(
                        reference, 9L, null, WalletMovementDirection.DEBIT,
                        new BigDecimal("2400"), null),
                processor.capture());

        Message message = processor.getValue().postProcessMessage(new Message(new byte[0], new MessageProperties()));
        assertThat(message.getMessageProperties().getDeliveryMode()).isEqualTo(MessageDeliveryMode.PERSISTENT);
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
                eq(RabbitMqConfiguration.EXCHANGE),
                eq(RabbitMqConfiguration.MOVEMENT_COMMAND_ROUTING_KEY),
                eq(new WalletMovementCommand(reference, null, 70L,
                        WalletMovementDirection.RESOLVE, new BigDecimal("2400"), "0712345678")),
                any(MessagePostProcessor.class));
    }
}
