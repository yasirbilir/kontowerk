package de.kontower.kontower.account.infrastructure.persistence;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;
import org.springframework.data.domain.Persistable;

/**
 * JPA mapping of the {@code deposit} table (Flyway migration {@code V7__create_deposit_table.sql}).
 * <p>
 * Like {@link TransferJpaEntity}, rows are only inserted: there is no {@code @Version}, every column is
 * {@code updatable = false}, and {@link #isNew()} always says yes, so that an id that is already stored
 * fails instead of overwriting the row. {@code currency} belongs to both amounts.
 */
@Entity
@Table(name = "deposit")
public class DepositJpaEntity implements Persistable<UUID> {

    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Column(name = "account_id", nullable = false, updatable = false)
    private UUID accountId;

    @Column(name = "amount", nullable = false, updatable = false, precision = 19, scale = 2)
    private BigDecimal amount;

    @Column(name = "currency", nullable = false, updatable = false, length = 3)
    private String currency;

    @Column(name = "balance_after", nullable = false, updatable = false, precision = 19, scale = 2)
    private BigDecimal balanceAfter;

    @Column(name = "executed_at", nullable = false, updatable = false)
    private Instant executedAt;

    @Column(name = "idempotency_key", nullable = false, updatable = false)
    private UUID idempotencyKey;

    /** Required by JPA; not for application code. */
    protected DepositJpaEntity() {
    }

    public DepositJpaEntity(UUID id, UUID accountId, BigDecimal amount, String currency, BigDecimal balanceAfter,
            Instant executedAt, UUID idempotencyKey) {
        this.id = Objects.requireNonNull(id, "id must not be null");
        this.accountId = Objects.requireNonNull(accountId, "accountId must not be null");
        this.amount = Objects.requireNonNull(amount, "amount must not be null");
        this.currency = Objects.requireNonNull(currency, "currency must not be null");
        this.balanceAfter = Objects.requireNonNull(balanceAfter, "balanceAfter must not be null");
        this.executedAt = Objects.requireNonNull(executedAt, "executedAt must not be null");
        this.idempotencyKey = Objects.requireNonNull(idempotencyKey, "idempotencyKey must not be null");
    }

    @Override
    public UUID getId() {
        return id;
    }

    /** Always {@code true}: deposits are inserted once and never updated. */
    @Override
    public boolean isNew() {
        return true;
    }

    public UUID getAccountId() {
        return accountId;
    }

    public BigDecimal getAmount() {
        return amount;
    }

    public String getCurrency() {
        return currency;
    }

    public BigDecimal getBalanceAfter() {
        return balanceAfter;
    }

    public Instant getExecutedAt() {
        return executedAt;
    }

    public UUID getIdempotencyKey() {
        return idempotencyKey;
    }

    /** Identity is the application-assigned id, which is never null and never changes. */
    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        return o instanceof DepositJpaEntity other && id != null && id.equals(other.getId());
    }

    @Override
    public int hashCode() {
        return Objects.hashCode(id);
    }

    @Override
    public String toString() {
        return "DepositJpaEntity[id=" + id + "]";
    }
}
