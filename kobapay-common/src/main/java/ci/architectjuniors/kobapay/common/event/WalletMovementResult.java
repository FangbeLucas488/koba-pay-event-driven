package ci.architectjuniors.kobapay.common.event;

import java.math.BigDecimal;
import java.util.UUID;

public record WalletMovementResult(
        UUID reference,
        boolean succeeded,
        BigDecimal balanceAfter,
        String failureCode,
        String failureMessage
) {
    public static WalletMovementResult succeeded(UUID reference, BigDecimal balanceAfter) {
        return new WalletMovementResult(reference, true, balanceAfter, null, null);
    }

    public static WalletMovementResult failed(UUID reference, String failureCode, String failureMessage) {
        return new WalletMovementResult(reference, false, null, failureCode, failureMessage);
    }
}
