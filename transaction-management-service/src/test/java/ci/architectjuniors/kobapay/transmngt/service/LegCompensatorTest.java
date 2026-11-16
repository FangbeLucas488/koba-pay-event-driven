package ci.architectjuniors.kobapay.transmngt.service;

import ci.architectjuniors.kobapay.transmngt.model.entity.TransactionEntity;
import ci.architectjuniors.kobapay.transmngt.model.entity.TransactionStatus;
import ci.architectjuniors.kobapay.transmngt.model.entity.TransactionType;
import ci.architectjuniors.kobapay.transmngt.repository.TransactionRepository;
import ci.architectjuniors.kobapay.transmngt.service.transaction.TransactionRecorder;
import org.junit.jupiter.api.Test;

import java.util.Optional;
import java.util.UUID;

import static ci.architectjuniors.kobapay.transmngt.service.ServiceTestData.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class LegCompensatorTest {

    @Test
    void createsAndPublishesOnePendingRefund() {
        UUID correlationReference = UUID.randomUUID();
        TransactionEntity succeededDebit = leg(
                100L, awa(), TransactionType.WITHDRAWAL, TransactionStatus.SUCCESS);
        TransactionEntity pendingRefund = leg(
                101L, awa(), TransactionType.DEPOSIT, TransactionStatus.PENDING);
        var recorder = mock(TransactionRecorder.class);
        var repository = mock(TransactionRepository.class);
        var publisher = mock(WalletMovementPublisher.class);
        when(repository.findFirstByReversalOfTransferReferenceAndType(
                correlationReference, TransactionType.DEPOSIT)).thenReturn(Optional.empty());
        when(recorder.open(any(LegDraft.class))).thenReturn(pendingRefund);

        new LegCompensator(recorder, repository, publisher)
                .scheduleUndo(succeededDebit, correlationReference);

        verify(publisher).publish(pendingRefund);
    }
}
