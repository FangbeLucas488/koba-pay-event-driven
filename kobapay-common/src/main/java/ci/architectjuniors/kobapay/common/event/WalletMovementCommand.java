package ci.architectjuniors.kobapay.common.event;

import java.math.BigDecimal;
import java.util.UUID;

public record WalletMovementCommand(
        UUID reference,
        Long walletId,
        WalletMovementDirection direction,
        BigDecimal amount
) {
}
