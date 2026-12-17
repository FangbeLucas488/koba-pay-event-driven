package ci.architectjuniors.kobapay.userwallet.model.entity;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.springframework.data.annotation.CreatedBy;
import org.springframework.data.jpa.domain.support.AuditingEntityListener;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/**
 * Records balance movements requested by transaction-management-service.
 *
 * <p>The {@code reference} is the idempotency key. Replaying a request after a timeout or retry
 * returns the original result without applying the balance change a second time.
 */
@Entity
@Table(name = "wallet_movements", indexes = {
        @Index(name = "idx_wallet_movements_wallet", columnList = "wallet_id")
})
@EntityListeners(AuditingEntityListener.class)
@Getter
@NoArgsConstructor
public class WalletMovementEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, unique = true, updatable = false)
    private UUID reference;

    // Store only the ID; this log replays responses rather than navigating relationships.
    @Column(name = "wallet_id", nullable = false, updatable = false)
    private Long walletId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10, updatable = false)
    private WalletMovementType type;

    @Column(nullable = false, precision = 19, scale = 0, updatable = false)
    private BigDecimal amount;

    @Column(name = "balance_after", nullable = false, precision = 19, scale = 0, updatable = false)
    private BigDecimal balanceAfter;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    /** Id of the user who started the movement (X-User-Id header of the command); null when the system did. */
    @CreatedBy
    @Column(name = "created_by", updatable = false, length = 100)
    private String createdBy;

    public WalletMovementEntity(UUID reference, Long walletId, WalletMovementType type, BigDecimal amount,
                                BigDecimal balanceAfter) {
        this.reference = reference;
        this.walletId = walletId;
        this.type = type;
        this.amount = amount;
        this.balanceAfter = balanceAfter;
    }

    @PrePersist
    void onCreate() {
        this.createdAt = Instant.now();
    }
}
