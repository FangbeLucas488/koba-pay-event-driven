package ci.architectjuniors.kobapay.transmngt.service;

import ci.architectjuniors.kobapay.transmngt.model.entity.TransactionEntity;
import ci.architectjuniors.kobapay.transmngt.model.entity.TransactionStatus;
import ci.architectjuniors.kobapay.transmngt.model.entity.TransactionType;
import ci.architectjuniors.kobapay.transmngt.repository.TransactionRepository;
import ci.architectjuniors.kobapay.transmngt.service.transaction.TransactionRecorder;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.UUID;

@Component
@RequiredArgsConstructor
public class LegCompensator {

    private static final String REFUND_DESCRIPTION = "Remboursement : opération interrompue";

    private final TransactionRecorder recorder;
    private final TransactionRepository transactionRepository;
    private final WalletMovementPublisher movementPublisher;

    public void scheduleUndo(TransactionEntity succeededLeg, UUID correlationReference) {
        TransactionType refundType = succeededLeg.getType() == TransactionType.DEPOSIT
                ? TransactionType.WITHDRAWAL
                : TransactionType.DEPOSIT;

        TransactionEntity refund = transactionRepository
                .findFirstByReversalOfTransferReferenceAndType(correlationReference, refundType)
                .orElseGet(() -> recorder.open(LegDraft.refunding(
                        succeededLeg, correlationReference, REFUND_DESCRIPTION)));

        if (refund.getStatus() == TransactionStatus.PENDING) {
            movementPublisher.publish(refund);
        }
    }
}
