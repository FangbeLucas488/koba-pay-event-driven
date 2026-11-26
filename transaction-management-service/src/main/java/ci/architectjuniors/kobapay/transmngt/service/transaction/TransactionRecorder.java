package ci.architectjuniors.kobapay.transmngt.service.transaction;

import ci.architectjuniors.kobapay.common.event.WalletSnapshot;
import ci.architectjuniors.kobapay.transmngt.model.entity.TransactionEntity;
import ci.architectjuniors.kobapay.transmngt.model.entity.TransactionStatus;
import ci.architectjuniors.kobapay.transmngt.model.entity.TransactionType;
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

/**
 * Writes of the transaction database. Methods that write several rows together keep {@code @Transactional} so that
 * the rows succeed or fail as a whole; a method that writes one row relies on the repository's own transaction.
 */
@Component
@RequiredArgsConstructor
public class TransactionRecorder {

    private final TransactionRepository transactionRepository;

    public TransactionEntity open(LegDraft draft) {
        return transactionRepository.save(newEntity(draft));
    }

    public List<TransactionEntity> openAll(LegDraft... drafts) {
        return transactionRepository.saveAll(
                Arrays.stream(drafts).map(TransactionRecorder::newEntity).toList());
    }

    public TransactionEntity markSuccess(Long id, BigDecimal balanceAfter) {
        TransactionEntity transaction = findOrThrow(id);
        transaction.setStatus(TransactionStatus.SUCCESS);
        transaction.setBalanceAfter(balanceAfter);
        transaction.setFailureReason(null);
        return transactionRepository.save(transaction);
    }

    public TransactionEntity markFailed(Long id, String reason) {
        TransactionEntity transaction = findOrThrow(id);
        transaction.setStatus(TransactionStatus.FAILED);
        transaction.setFailureReason(reason);
        return transactionRepository.save(transaction);
    }

    public void resolveWallet(Long id, WalletSnapshot wallet) {
        TransactionEntity transaction = findOrThrow(id);
        applyWallet(transaction, wallet);
        transactionRepository.save(transaction);
    }

    @Transactional
    public void resolveTransfer(UUID transferReference, WalletSnapshot sender, WalletSnapshot recipient) {
        for (TransactionEntity leg : transactionRepository.findAllByTransferReference(transferReference)) {
            if (leg.getType() == TransactionType.WITHDRAWAL) {
                if (sender != null) {
                    applyWallet(leg, sender);
                }
                if (recipient != null) {
                    applyCounterparty(leg, recipient);
                }
            } else {
                if (recipient != null) {
                    applyWallet(leg, recipient);
                }
                if (sender != null) {
                    applyCounterparty(leg, sender);
                }
            }
        }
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

    public void markReversed(Long id) {
        TransactionEntity transaction = findOrThrow(id);
        transaction.setReversedAt(Instant.now());
        transactionRepository.save(transaction);
    }

    @Transactional
    public void markTransferReversed(UUID transferReference) {
        Instant reversedAt = Instant.now();
        for (TransactionEntity leg : transactionRepository.findAllByTransferReference(transferReference)) {
            leg.setReversedAt(reversedAt);
        }
    }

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

    private static void applyWallet(TransactionEntity transaction, WalletSnapshot wallet) {
        transaction.setWalletId(wallet.id());
        transaction.setUserId(wallet.userId());
        transaction.setOwnerFirstName(wallet.ownerFirstName());
        transaction.setOwnerLastName(wallet.ownerLastName());
    }

    private static void applyCounterparty(TransactionEntity transaction, WalletSnapshot counterparty) {
        transaction.setCounterpartyWalletId(counterparty.id());
        transaction.setCounterpartyUserId(counterparty.userId());
        transaction.setCounterpartyFirstName(counterparty.ownerFirstName());
        transaction.setCounterpartyLastName(counterparty.ownerLastName());
        transaction.setCounterpartyPhoneNumber(counterparty.ownerPhoneNumber());
    }

    private TransactionEntity findOrThrow(Long id) {
        return transactionRepository.findById(id)
                .orElseThrow(() -> new IllegalStateException("Transaction %d introuvable".formatted(id)));
    }
}
