package ci.architectjuniors.kobapay.transmngt.service;

import ci.architectjuniors.kobapay.common.event.WalletMovementResult;
import ci.architectjuniors.kobapay.transmngt.model.entity.TransactionEntity;
import ci.architectjuniors.kobapay.transmngt.model.entity.TransactionStatus;
import ci.architectjuniors.kobapay.transmngt.model.entity.TransactionType;
import ci.architectjuniors.kobapay.transmngt.repository.TransactionRepository;
import ci.architectjuniors.kobapay.transmngt.service.transaction.TransactionRecorder;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Optional;

/**
 * Applies the outcome of a wallet movement to the transactions. The caller must hold the {@code result:publish}
 * scope: it is checked against the {@code SecurityContext} that {@link WalletMovementResultListener} fills from
 * the validated JWT of the message. This must stay a separate bean, because {@code @PreAuthorize} works through a
 * proxy.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class WalletMovementResultHandler {

    private final TransactionRepository transactionRepository;
    private final TransactionRecorder recorder;
    private final WalletMovementPublisher movementPublisher;
    private final LegCompensator compensator;

    @PreAuthorize("hasAuthority('SCOPE_result:publish')")
    @Transactional
    public void handle(WalletMovementResult result) {
        Optional<TransactionEntity> matching = transactionRepository.findByReference(result.reference());
        if (matching.isEmpty()) {
            log.warn("RabbitMQ result ignored: transaction {} not found", result.reference());
            return;
        }

        TransactionEntity leg = matching.get();
        if (contradictsFinalStatus(leg, result)) {
            log.error("RECONCILIATION REQUIRED: result of {} (succeeded={}) contradicts the final status {}; ignored",
                    leg.getReference(), result.succeeded(), leg.getStatus());
            return;
        }
        if (result.succeeded() && result.balanceAfter() == null) {
            handleTransferResolution(leg, result);
            return;
        }
        resolveWallets(leg, result);
        if (isCompensation(leg)) {
            handleCompensationResult(leg, result);
            return;
        }

        if (!result.succeeded()) {
            handleFailure(leg, result);
            return;
        }

        recorder.markSuccess(leg.getId(), result.balanceAfter());
        if (leg.getTransferReference() == null) {
            return;
        }

        if (leg.getReversalOfTransferReference() != null) {
            handleReversalSuccess(leg);
        } else {
            handleTransferSuccess(leg);
        }
    }

    private void handleTransferResolution(TransactionEntity leg, WalletMovementResult result) {
        if (leg.getTransferReference() == null
                || leg.getType() != TransactionType.WITHDRAWAL
                || leg.getReversalOfTransferReference() != null
                || result.wallet() == null
                || result.counterparty() == null) {
            throw new IllegalStateException(
                    "Invalid wallet resolution for transaction " + leg.getReference());
        }

        recorder.resolveTransfer(leg.getTransferReference(), result.wallet(), result.counterparty());
        TransactionEntity resolvedDebit = transactionRepository.findByReference(leg.getReference())
                .orElseThrow(() -> new IllegalStateException(
                        "Transaction " + leg.getReference() + " not found after resolution"));
        movementPublisher.publish(resolvedDebit);
    }

    private void resolveWallets(TransactionEntity leg, WalletMovementResult result) {
        if (result.wallet() == null) {
            return;
        }

        if (leg.getTransferReference() != null
                && leg.getReversalOfTransferReference() == null
                && leg.getType() == TransactionType.WITHDRAWAL) {
            recorder.resolveTransfer(leg.getTransferReference(), result.wallet(), result.counterparty());
        } else if (leg.getTransferReference() == null) {
            recorder.resolveWallet(leg.getId(), result.wallet());
        }
    }

    private void handleTransferSuccess(TransactionEntity leg) {
        if (leg.getType() != TransactionType.WITHDRAWAL) {
            return;
        }

        findLeg(leg.getTransferReference(), TransactionType.DEPOSIT)
                .filter(next -> next.getStatus() == TransactionStatus.PENDING)
                .ifPresent(movementPublisher::publish);
    }

    private void handleReversalSuccess(TransactionEntity leg) {
        if (leg.getType() == TransactionType.WITHDRAWAL) {
            findLeg(leg.getTransferReference(), TransactionType.DEPOSIT)
                    .filter(next -> next.getStatus() == TransactionStatus.PENDING)
                    .ifPresent(movementPublisher::publish);
        } else {
            recorder.markTransferReversed(leg.getReversalOfTransferReference());
        }
    }

    private void handleFailure(TransactionEntity leg, WalletMovementResult result) {
        String reason = failureReason(result);

        if (leg.getTransferReference() != null && leg.getReversalOfTransferReference() != null) {
            if (leg.getType() == TransactionType.WITHDRAWAL) {
                recorder.releaseFailedReversal(leg.getTransferReference(), reason);
            } else {
                recorder.markFailed(leg.getId(), reason);
                findLeg(leg.getTransferReference(), TransactionType.WITHDRAWAL)
                        .filter(debit -> debit.getStatus() == TransactionStatus.SUCCESS)
                        .ifPresent(debit -> compensator.scheduleUndo(debit, leg.getTransferReference()));
            }
            return;
        }

        if (leg.getTransferReference() != null) {
            recorder.markFailed(leg.getId(), reason);
            if (leg.getType() == TransactionType.WITHDRAWAL) {
                findLeg(leg.getTransferReference(), TransactionType.DEPOSIT)
                        .ifPresent(unusedCredit -> recorder.discard(unusedCredit.getId()));
            } else {
                findLeg(leg.getTransferReference(), TransactionType.WITHDRAWAL)
                        .filter(debit -> debit.getStatus() == TransactionStatus.SUCCESS)
                        .ifPresent(debit -> compensator.scheduleUndo(debit, leg.getTransferReference()));
            }
            return;
        }

        recorder.markFailed(leg.getId(), reason);
    }

    private void handleCompensationResult(TransactionEntity compensation, WalletMovementResult result) {
        if (!result.succeeded()) {
            log.error(
                    "RECONCILIATION REQUIRED: compensation {} rejected ({}); the transaction remains PENDING",
                    compensation.getReference(),
                    failureReason(result));
            return;
        }

        recorder.markSuccess(compensation.getId(), result.balanceAfter());
        List<TransactionEntity> relatedLegs = transactionRepository.findAllByTransferReference(
                compensation.getReversalOfTransferReference());

        Optional<TransactionEntity> withdrawal = relatedLegs.stream()
                .filter(leg -> leg.getType() == TransactionType.WITHDRAWAL)
                .findFirst();

        if (relatedLegs.stream().anyMatch(leg -> leg.getReversalOfTransferReference() != null)) {
            withdrawal.ifPresent(leg -> recorder.markReversed(leg.getId()));
            recorder.releaseFailedReversal(
                    compensation.getReversalOfTransferReference(),
                    "Reversal compensated after refund failure");
        } else {
            withdrawal.ifPresent(leg -> recorder.markReversed(leg.getId()));
        }
    }

    private Optional<TransactionEntity> findLeg(java.util.UUID transferReference, TransactionType type) {
        return transactionRepository.findAllByTransferReference(transferReference).stream()
                .filter(leg -> leg.getType() == type)
                .findFirst();
    }

    /**
     * A final status is never overwritten by a contradicting result: a redelivered
     * or forged message could
     * otherwise turn a FAILED leg into SUCCESS (and trigger the next leg of a
     * transfer) or the opposite.
     * A repeated result in the same direction is still processed, so a crash
     * between two steps heals itself.
     * Resolution results (success without balance) never end a leg and are not
     * concerned.
     */
    private static boolean contradictsFinalStatus(TransactionEntity leg, WalletMovementResult result) {
        boolean resolution = result.succeeded() && result.balanceAfter() == null;
        if (resolution) {
            return false;
        }
        return (leg.getStatus() == TransactionStatus.SUCCESS && !result.succeeded())
                || (leg.getStatus() == TransactionStatus.FAILED && result.succeeded());
    }

    private static boolean isCompensation(TransactionEntity leg) {
        return leg.getTransferReference() == null && leg.getReversalOfTransferReference() != null;
    }

    private static String failureReason(WalletMovementResult result) {
        String reason = result.failureCode() == null
                ? result.failureMessage()
                : result.failureCode() + ": " + result.failureMessage();
        if (reason == null || reason.isBlank()) {
            return "Wallet movement failed";
        }
        return reason.length() <= 255 ? reason : reason.substring(0, 255);
    }
}
