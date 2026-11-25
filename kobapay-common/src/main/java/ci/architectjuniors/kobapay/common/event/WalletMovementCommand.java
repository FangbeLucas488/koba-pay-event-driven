package ci.architectjuniors.kobapay.common.event;

import java.math.BigDecimal;
import java.util.UUID;

/**
 * Wallet movement command sent by {@code transaction-management-service} to {@code user-wallet-service} through
 * RabbitMQ.
 *
 * <p>This is a pure business object. The inter-service JWT that authenticates the sender is NOT part of it: it
 * travels in the {@code Authorization} header of the message (see {@code BearerTokenPostProcessor}) and is validated
 * by the consumer before this command is looked at.
 */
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
