package ci.architectjuniors.kobapay.common.event;

import java.math.BigDecimal;
import java.util.UUID;

public record WalletMovementCommand(
        UUID reference,
        Long walletId,
        Long userId,
        WalletMovementDirection direction,
        BigDecimal amount,
        String counterpartyPhoneNumber
) {
    public WalletMovementCommand(UUID reference, Long walletId, WalletMovementDirection direction,
                                 BigDecimal amount) {
        this(reference, walletId, null, direction, amount, null);
    }
}
