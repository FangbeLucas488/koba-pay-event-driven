package ci.architectjuniors.kobapay.common.event;

import java.math.BigDecimal;
import java.util.UUID;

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
