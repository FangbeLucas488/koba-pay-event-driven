package ci.architectjuniors.kobapay.common.event;

import java.math.BigDecimal;
import java.util.UUID;

/**
 * Outcome of a wallet movement, sent by {@code user-wallet-service} to {@code transaction-management-service}.
 *
 * <p>{@code serviceToken} is the inter-service JWT issued by Keycloak to user-wallet-service
 * (client_credentials grant). The consumer validates it before changing the status of any transaction, so a
 * forged "succeeded" message cannot validate a transaction that was never executed.
 */
public record WalletMovementResult(
        UUID reference,
        boolean succeeded,
        BigDecimal balanceAfter,
        String failureCode,
        String failureMessage,
        WalletSnapshot wallet,
        WalletSnapshot counterparty,
        String serviceToken
) {
    /** Same result carrying the service token of the sender. */
    public WalletMovementResult withServiceToken(String token) {
        return new WalletMovementResult(reference, succeeded, balanceAfter, failureCode, failureMessage, wallet,
                counterparty, token);
    }

    /** Never print the bearer token in logs. */
    @Override
    public String toString() {
        return "WalletMovementResult[reference=" + reference + ", succeeded=" + succeeded + ", balanceAfter="
                + balanceAfter + ", failureCode=" + failureCode + "]";
    }

    public static WalletMovementResult succeeded(UUID reference, BigDecimal balanceAfter) {
        return succeeded(reference, balanceAfter, null, null);
    }

    public static WalletMovementResult succeeded(UUID reference, BigDecimal balanceAfter,
                                                 WalletSnapshot wallet, WalletSnapshot counterparty) {
        return new WalletMovementResult(reference, true, balanceAfter, null, null, wallet, counterparty, null);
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
        return new WalletMovementResult(reference, false, null, failureCode, failureMessage, wallet, counterparty, null);
    }
}
