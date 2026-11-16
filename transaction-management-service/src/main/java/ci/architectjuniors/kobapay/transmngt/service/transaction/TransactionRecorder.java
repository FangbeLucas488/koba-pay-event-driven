package ci.architectjuniors.kobapay.transmngt.service.transaction;

import ci.architectjuniors.kobapay.transmngt.model.entity.TransactionEntity;
import ci.architectjuniors.kobapay.transmngt.model.entity.TransactionStatus;
import ci.architectjuniors.kobapay.transmngt.repository.TransactionRepository;
import ci.architectjuniors.kobapay.transmngt.service.LegDraft;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;

@Component
@RequiredArgsConstructor
public class TransactionRecorder {

    private final TransactionRepository transactionRepository;

    @Transactional
    public TransactionEntity open(LegDraft draft) {
        return transactionRepository.save(newEntity(draft));
    }

    @Transactional
    public List<TransactionEntity> openAll(LegDraft... drafts) {
        return transactionRepository.saveAll(
                Arrays.stream(drafts).map(TransactionRecorder::newEntity).toList());
    }

    @Transactional
    public TransactionEntity markSuccess(Long id, BigDecimal balanceAfter) {
        TransactionEntity transaction = findOrThrow(id);
        transaction.setStatus(TransactionStatus.SUCCESS);
        transaction.setBalanceAfter(balanceAfter);
        transaction.setFailureReason(null);
        return transactionRepository.save(transaction);
    }

    @Transactional
    public TransactionEntity markFailed(Long id, String reason) {
        TransactionEntity transaction = findOrThrow(id);
        transaction.setStatus(TransactionStatus.FAILED);
        transaction.setFailureReason(reason);
        return transactionRepository.save(transaction);
    }

    @Transactional
    public void releaseFailedReversal(UUID reversalReference, String reason) {
        List<TransactionEntity> reversalLegs = transactionRepository.findAllByTransferReference(reversalReference);
        for (TransactionEntity leg : reversalLegs) {
            leg.setStatus(TransactionStatus.FAILED);
            leg.setFailureReason(reason);
            leg.setReversalOfTransferReference(null);
        }
    }

    @Transactional
    public void markReversed(Long id) {
        findOrThrow(id).setReversedAt(Instant.now());
    }

    @Transactional
    public void markTransferReversed(UUID transferReference) {
        Instant reversedAt = Instant.now();
        for (TransactionEntity leg : transactionRepository.findAllByTransferReference(transferReference)) {
            leg.setReversedAt(reversedAt);
        }
    }

    @Transactional
    public void discard(Long id) {
        transactionRepository.deleteById(id);
    }

    public static TransactionEntity newEntity(LegDraft draft) {
        TransactionEntity transaction = new TransactionEntity();
        transaction.setWalletId(draft.walletId());
        transaction.setUserId(draft.userId());
        transaction.setOwnerFirstName(draft.ownerFirstName());
        transaction.setOwnerLastName(draft.ownerLastName());
        transaction.setType(draft.type());
        transaction.setStatus(TransactionStatus.PENDING);
        transaction.setAmount(draft.amount());
        transaction.setDescription(draft.description());
        transaction.setTransferReference(draft.transferReference());
        transaction.setReversalOfTransferReference(draft.reversalOfTransferReference());

        LegDraft.Counterparty other = draft.counterparty();
        if (other != null) {
            transaction.setCounterpartyWalletId(other.walletId());
            transaction.setCounterpartyUserId(other.userId());
            transaction.setCounterpartyFirstName(other.firstName());
            transaction.setCounterpartyLastName(other.lastName());
            transaction.setCounterpartyPhoneNumber(other.phoneNumber());
        }
        return transaction;
    }

    private TransactionEntity findOrThrow(Long id) {
        return transactionRepository.findById(id)
                .orElseThrow(() -> new IllegalStateException("Transaction %d introuvable".formatted(id)));
    }
}
