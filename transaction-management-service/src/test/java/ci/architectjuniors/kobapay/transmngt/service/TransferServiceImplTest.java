package ci.architectjuniors.kobapay.transmngt.service;

import ci.architectjuniors.kobapay.transmngt.model.dto.TransferRequest;
import ci.architectjuniors.kobapay.transmngt.model.entity.TransactionStatus;
import ci.architectjuniors.kobapay.transmngt.model.entity.TransactionType;
import ci.architectjuniors.kobapay.transmngt.model.mapper.TransactionMapper;
import ci.architectjuniors.kobapay.transmngt.service.transaction.TransactionRecorder;
import ci.architectjuniors.kobapay.transmngt.service.transfer.TransferServiceImpl;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.List;
import java.util.UUID;

import static ci.architectjuniors.kobapay.transmngt.service.ServiceTestData.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class TransferServiceImplTest {

    private final TransactionRecorder recorder = mock(TransactionRecorder.class);
    private final WalletMovementPublisher movementPublisher = mock(WalletMovementPublisher.class);
    private final TransactionMapper mapper = mock(TransactionMapper.class);

    @Test
    void transferOpensBothPendingLegsAndPublishesOnlyTheSenderDebit() {
        var debit = transferLeg(100L, awa(), TransactionType.WITHDRAWAL,
                TransactionStatus.PENDING, moussa(), UUID.randomUUID());
        var credit = transferLeg(101L, moussa(), TransactionType.DEPOSIT,
                TransactionStatus.PENDING, awa(), UUID.randomUUID());
        var expected = response(100L);
        when(recorder.openAll(any(LegDraft.class), any(LegDraft.class))).thenReturn(List.of(debit, credit));
        when(mapper.toResponse(debit)).thenReturn(expected);

        assertThat(new TransferServiceImpl(recorder, movementPublisher, mapper)
                .transfer(10L, new TransferRequest("0712345678", AMOUNT))).isSameAs(expected);

        verify(movementPublisher).publishTransferResolution(debit);
        verify(movementPublisher, never()).publish(debit);
        verify(movementPublisher, never()).publish(credit);
        ArgumentCaptor<LegDraft> debitDraft = ArgumentCaptor.forClass(LegDraft.class);
        ArgumentCaptor<LegDraft> creditDraft = ArgumentCaptor.forClass(LegDraft.class);
        verify(recorder).openAll(debitDraft.capture(), creditDraft.capture());
        assertThat(debitDraft.getValue().walletId()).isNull();
        assertThat(debitDraft.getValue().userId()).isEqualTo(10L);
        assertThat(debitDraft.getValue().counterparty().phoneNumber()).isEqualTo("0712345678");
        assertThat(creditDraft.getValue().walletId()).isNull();
        assertThat(creditDraft.getValue().type()).isEqualTo(TransactionType.DEPOSIT);
    }
}
