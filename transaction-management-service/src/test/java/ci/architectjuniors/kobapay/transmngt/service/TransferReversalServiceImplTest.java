package ci.architectjuniors.kobapay.transmngt.service;

import ci.architectjuniors.kobapay.transmngt.model.entity.TransactionEntity;
import ci.architectjuniors.kobapay.transmngt.model.entity.TransactionStatus;
import ci.architectjuniors.kobapay.transmngt.model.entity.TransactionType;
import ci.architectjuniors.kobapay.transmngt.model.mapper.TransactionMapper;
import ci.architectjuniors.kobapay.transmngt.service.transferReversal.TransferReversalRecorder;
import ci.architectjuniors.kobapay.transmngt.service.transferReversal.TransferReversalServiceImpl;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static ci.architectjuniors.kobapay.transmngt.service.ServiceTestData.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

class TransferReversalServiceImplTest {

    @Test
    void publishesRecipientDebitAndReturnsPendingSenderRefund() {
        UUID transferReference = UUID.randomUUID();
        TransactionEntity recipientDebit = reversalLeg(200L, TransactionType.WITHDRAWAL);
        TransactionEntity senderRefund = reversalLeg(201L, TransactionType.DEPOSIT);
        var claim = new TransferReversalRecorder.ReversalClaim(10L, 11L, recipientDebit, senderRefund);
        var recorder = mock(TransferReversalRecorder.class);
        var publisher = mock(WalletMovementPublisher.class);
        var mapper = mock(TransactionMapper.class);
        var expected = response(201L);
        when(recorder.claim(transferReference)).thenReturn(claim);
        when(mapper.toResponse(senderRefund)).thenReturn(expected);

        assertThat(new TransferReversalServiceImpl(recorder, publisher, mapper).reverse(transferReference))
                .isSameAs(expected);

        verify(publisher).publish(recipientDebit);
        verify(publisher, never()).publish(senderRefund);
    }

    private static TransactionEntity reversalLeg(Long id, TransactionType type) {
        TransactionEntity entity = transferLeg(id,
                type == TransactionType.WITHDRAWAL ? moussa() : awa(),
                type,
                TransactionStatus.PENDING,
                type == TransactionType.WITHDRAWAL ? awa() : moussa(),
                UUID.randomUUID());
        entity.setReversalOfTransferReference(UUID.randomUUID());
        return entity;
    }
}
