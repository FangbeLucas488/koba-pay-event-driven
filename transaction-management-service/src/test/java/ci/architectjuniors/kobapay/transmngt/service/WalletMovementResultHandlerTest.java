package ci.architectjuniors.kobapay.transmngt.service;

import ci.architectjuniors.kobapay.common.event.WalletMovementResult;
import ci.architectjuniors.kobapay.common.event.WalletSnapshot;
import ci.architectjuniors.kobapay.transmngt.model.entity.TransactionEntity;
import ci.architectjuniors.kobapay.transmngt.model.entity.TransactionStatus;
import ci.architectjuniors.kobapay.transmngt.model.entity.TransactionType;
import ci.architectjuniors.kobapay.transmngt.repository.TransactionRepository;
import ci.architectjuniors.kobapay.transmngt.service.transaction.TransactionRecorder;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.mockito.Mockito.*;

class WalletMovementResultHandlerTest {

    private final TransactionRepository transactionRepository = mock(TransactionRepository.class);
    private final TransactionRecorder recorder = mock(TransactionRecorder.class);
    private final WalletMovementPublisher publisher = mock(WalletMovementPublisher.class);
    private final LegCompensator compensator = mock(LegCompensator.class);
    private final WalletMovementResultHandler handler = new WalletMovementResultHandler(
            transactionRepository, recorder, publisher, compensator);

    @Test
    void successfulTransferDebitFinalizesItAndPublishesTheRecipientCredit() {
        UUID reference = UUID.randomUUID();
        UUID transferReference = UUID.randomUUID();
        TransactionEntity debit = leg(1L, reference, transferReference, TransactionType.WITHDRAWAL);
        TransactionEntity credit = leg(2L, UUID.randomUUID(), transferReference, TransactionType.DEPOSIT);
        when(transactionRepository.findByReference(reference)).thenReturn(Optional.of(debit));
        when(transactionRepository.findAllByTransferReference(transferReference))
                .thenReturn(List.of(debit, credit));

        handler.handle(WalletMovementResult.succeeded(reference, new BigDecimal("8000")));

        verify(recorder).markSuccess(1L, new BigDecimal("8000"));
        verify(publisher).publish(credit);
    }

    @Test
    void transferResultResolvesBothWalletsBeforeContinuingTheSaga() {
        UUID reference = UUID.randomUUID();
        UUID transferReference = UUID.randomUUID();
        TransactionEntity debit = leg(1L, reference, transferReference, TransactionType.WITHDRAWAL);
        TransactionEntity credit = leg(2L, UUID.randomUUID(), transferReference, TransactionType.DEPOSIT);
        WalletSnapshot sender = new WalletSnapshot(7L, 70L, "Awa", "Kouassi", "+2250701020304");
        WalletSnapshot recipient = new WalletSnapshot(8L, 80L, "Moussa", "Traore", "+2250712345678");
        when(transactionRepository.findByReference(reference)).thenReturn(Optional.of(debit));
        when(transactionRepository.findAllByTransferReference(transferReference))
                .thenReturn(List.of(debit, credit));

        handler.handle(WalletMovementResult.succeeded(reference, new BigDecimal("8000"), sender, recipient));

        verify(recorder).resolveTransfer(transferReference, sender, recipient);
        verify(recorder).markSuccess(1L, new BigDecimal("8000"));
        verify(publisher).publish(credit);
    }

    @Test
    void successfulTransferResolutionPublishesDebitOnlyAfterPersistingWalletSnapshots() {
        UUID reference = UUID.randomUUID();
        UUID transferReference = UUID.randomUUID();
        TransactionEntity debit = leg(1L, reference, transferReference, TransactionType.WITHDRAWAL);
        WalletSnapshot sender = new WalletSnapshot(7L, 70L, "Awa", "Kouassi", "+2250701020304");
        WalletSnapshot recipient = new WalletSnapshot(8L, 80L, "Moussa", "Traore", "+2250712345678");
        when(transactionRepository.findByReference(reference)).thenReturn(Optional.of(debit));

        handler.handle(WalletMovementResult.resolved(reference, sender, recipient));

        verify(recorder).resolveTransfer(transferReference, sender, recipient);
        verify(transactionRepository, org.mockito.Mockito.times(2)).findByReference(reference);
        verify(publisher).publish(debit);
        verify(recorder, never()).markSuccess(any(), any());
    }

    @Test
    void failedTransferDebitMarksItFailedAndDiscardsTheUnstartedCredit() {
        UUID reference = UUID.randomUUID();
        UUID transferReference = UUID.randomUUID();
        TransactionEntity debit = leg(1L, reference, transferReference, TransactionType.WITHDRAWAL);
        TransactionEntity credit = leg(2L, UUID.randomUUID(), transferReference, TransactionType.DEPOSIT);
        when(transactionRepository.findByReference(reference)).thenReturn(Optional.of(debit));
        when(transactionRepository.findAllByTransferReference(transferReference))
                .thenReturn(List.of(debit, credit));

        handler.handle(WalletMovementResult.failed(reference, "INSUFFICIENT_BALANCE", "Solde insuffisant"));

        verify(recorder).markFailed(1L, "INSUFFICIENT_BALANCE: Solde insuffisant");
        verify(recorder).discard(2L);
        verifyNoInteractions(publisher, compensator);
    }

    @Test
    void failedTransferCreditSchedulesARefundForTheSuccessfulDebit() {
        UUID reference = UUID.randomUUID();
        UUID transferReference = UUID.randomUUID();
        TransactionEntity debit = leg(1L, UUID.randomUUID(), transferReference, TransactionType.WITHDRAWAL);
        debit.setStatus(TransactionStatus.SUCCESS);
        TransactionEntity credit = leg(2L, reference, transferReference, TransactionType.DEPOSIT);
        when(transactionRepository.findByReference(reference)).thenReturn(Optional.of(credit));
        when(transactionRepository.findAllByTransferReference(transferReference))
                .thenReturn(List.of(debit, credit));

        handler.handle(WalletMovementResult.failed(reference, "BUSINESS_RULE", "Refusé"));

        verify(recorder).markFailed(2L, "BUSINESS_RULE: Refusé");
        verify(compensator).scheduleUndo(debit, transferReference);
    }

    @Test
    void failedReversalDebitReleasesTheReversalForRetry() {
        UUID reference = UUID.randomUUID();
        UUID reversalReference = UUID.randomUUID();
        TransactionEntity debit = leg(1L, reference, reversalReference, TransactionType.WITHDRAWAL);
        debit.setReversalOfTransferReference(UUID.randomUUID());
        when(transactionRepository.findByReference(reference)).thenReturn(Optional.of(debit));

        handler.handle(WalletMovementResult.failed(reference, "INSUFFICIENT_BALANCE", "Solde insuffisant"));

        verify(recorder).releaseFailedReversal(
                reversalReference, "INSUFFICIENT_BALANCE: Solde insuffisant");
        verifyNoInteractions(publisher, compensator);
    }

    @Test
    void successfulReversalDebitPublishesTheSenderRefund() {
        UUID reference = UUID.randomUUID();
        UUID reversalReference = UUID.randomUUID();
        UUID originalTransferReference = UUID.randomUUID();
        TransactionEntity recipientDebit = leg(
                1L, reference, reversalReference, TransactionType.WITHDRAWAL);
        recipientDebit.setReversalOfTransferReference(originalTransferReference);
        TransactionEntity senderRefund = leg(
                2L, UUID.randomUUID(), reversalReference, TransactionType.DEPOSIT);
        senderRefund.setReversalOfTransferReference(originalTransferReference);
        when(transactionRepository.findByReference(reference)).thenReturn(Optional.of(recipientDebit));
        when(transactionRepository.findAllByTransferReference(reversalReference))
                .thenReturn(List.of(recipientDebit, senderRefund));

        handler.handle(WalletMovementResult.succeeded(reference, new BigDecimal("8000")));

        verify(recorder).markSuccess(1L, new BigDecimal("8000"));
        verify(publisher).publish(senderRefund);
    }

    @Test
    void successfulReversalRefundMarksTheOriginalTransferReversed() {
        UUID reference = UUID.randomUUID();
        UUID reversalReference = UUID.randomUUID();
        UUID originalTransferReference = UUID.randomUUID();
        TransactionEntity senderRefund = leg(
                2L, reference, reversalReference, TransactionType.DEPOSIT);
        senderRefund.setReversalOfTransferReference(originalTransferReference);
        when(transactionRepository.findByReference(reference)).thenReturn(Optional.of(senderRefund));

        handler.handle(WalletMovementResult.succeeded(reference, new BigDecimal("12000")));

        verify(recorder).markSuccess(2L, new BigDecimal("12000"));
        verify(recorder).markTransferReversed(originalTransferReference);
    }

    @Test
    void successfulCompensationMarksTheOriginalDebitAsReversed() {
        UUID reference = UUID.randomUUID();
        UUID transferReference = UUID.randomUUID();
        TransactionEntity compensation = leg(
                3L, reference, null, TransactionType.DEPOSIT);
        compensation.setReversalOfTransferReference(transferReference);
        TransactionEntity debit = leg(
                1L, UUID.randomUUID(), transferReference, TransactionType.WITHDRAWAL);
        TransactionEntity credit = leg(
                2L, UUID.randomUUID(), transferReference, TransactionType.DEPOSIT);
        when(transactionRepository.findByReference(reference)).thenReturn(Optional.of(compensation));
        when(transactionRepository.findAllByTransferReference(transferReference))
                .thenReturn(List.of(debit, credit));

        handler.handle(WalletMovementResult.succeeded(reference, new BigDecimal("12000")));

        verify(recorder).markSuccess(3L, new BigDecimal("12000"));
        verify(recorder).markReversed(1L);
    }

    private static TransactionEntity leg(Long id, UUID reference, UUID transferReference, TransactionType type) {
        TransactionEntity entity = new TransactionEntity();
        entity.setId(id);
        entity.setReference(reference);
        entity.setTransferReference(transferReference);
        entity.setType(type);
        entity.setStatus(TransactionStatus.PENDING);
        return entity;
    }
}
