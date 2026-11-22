package ci.architectjuniors.kobapay.common.event;

import java.math.BigDecimal;
import java.util.UUID;

/**
 * Wallet movement command sent by {@code transaction-management-service} to
 * {@code user-wallet-service} via RabbitMQ.
 *
 * <p>The {@code serviceToken} field contains the inter-service authentication JWT issued by Keycloak
 * (client_credentials grant). The consuming service validates this JWT (signature, issuer, audience,
 * scopes) before executing any business logic, preventing an attacker from injecting fake messages.
 */
public record WalletMovementCommand(
        UUID reference,
        Long walletId,
        Long userId,
        WalletMovementDirection direction,
        BigDecimal amount,
        String counterpartyPhoneNumber,
        String serviceToken
) {
    public WalletMovementCommand(UUID reference, Long walletId, WalletMovementDirection direction,
                                 BigDecimal amount) {
        this(reference, walletId, null, direction, amount, null, null);
    }

    /** Constructeur de compatibilité sans token de service (tests et usages hors RabbitMQ). */
    public WalletMovementCommand(UUID reference, Long walletId, Long userId,
                                 WalletMovementDirection direction, BigDecimal amount,
                                 String counterpartyPhoneNumber) {
        this(reference, walletId, userId, direction, amount, counterpartyPhoneNumber, null);
    }

    /** Returns a copy of this command carrying the inter-service token. */
    public WalletMovementCommand withServiceToken(String token) {
        return new WalletMovementCommand(reference, walletId, userId, direction, amount,
                counterpartyPhoneNumber, token);
    }

    /** Never print the bearer token in logs. */
    @Override
    public String toString() {
        return "WalletMovementCommand[reference=" + reference + ", walletId=" + walletId + ", userId=" + userId
                + ", direction=" + direction + ", amount=" + amount + "]";
    }
}
