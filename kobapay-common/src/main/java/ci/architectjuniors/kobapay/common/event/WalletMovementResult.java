package ci.architectjuniors.kobapay.common.event;

import java.math.BigDecimal;
import java.util.UUID;

/**
 * Outcome of a wallet movement, sent by {@code user-wallet-service} to {@code transaction-management-service}.
 *
 * <p>This is a pure business object. The inter-service JWT that authenticates the sender is NOT part of it: it
 * travels in the {@code Authorization} header of the message (see {@code BearerTokenPostProcessor}) and is validated
 * by the consumer before the result is applied, so a forged "succeeded" message cannot validate a transaction that
 * was never executed.
 */
public record WalletMovementResult(
        UUID reference,
        boolean succeeded,
        BigDecimal balanceAfter,
        String failureCode,
        String failureMessage,
        WalletSnapshot wallet,
        WalletSnapshot counterparty
) {

    public static WalletMovementResult succeeded(UUID reference, BigDecimal balanceAfter) {
        return succeeded(reference, balanceAfter, null, null);
    }

    public static WalletMovementResult succeeded(UUID reference, BigDecimal balanceAfter,
                                                 WalletSnapshot wallet, WalletSnapshot counterparty) {
        return new WalletMovementResult(reference, true, balanceAfter, null, null, wallet, counterparty);
    }

    public static WalletMovementResult resolved(UUID reference, WalletSnapshot wallet,
                                                WalletSnapshot counterparty) {
        return succeeded(reference, null, wallet, counterparty);
    }

    public static WalletMovementResult failed(UUID reference, String failureCode, String failureMessage) {
        return failed(reference, failureCode, failureMessage, null, null);
    }

    public static WalletMovementResult failed(UUID reference, String failureCode, String failureMessage,
                                              WalletSnapshot wallet, WalletSnapshot counterparty) {
        return new WalletMovementResult(reference, false, null, failureCode, failureMessage, wallet, counterparty);
    }
}
