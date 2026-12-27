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
 * JPA mapping of the {@code transfer} table (Flyway migration {@code V3__create_transfer_table.sql}).
 * <p>
 * Like {@link AccountJpaEntity}, this is a persistence model without business rules. Rows are only
 * inserted, so there is no {@code @Version} and every column is {@code updatable = false}.
 * <p>
 * The application assigns the id, so Spring Data cannot tell from it whether a row is new.
 * {@link #isNew()} always says yes: {@code save} then runs a plain INSERT, without a SELECT
 * first, and an id that is already stored fails instead of overwriting the row.
 */
@Entity
@Table(name = "transfer")
public class TransferJpaEntity implements Persistable<UUID> {

    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Column(name = "source_account_id", nullable = false, updatable = false)
    private UUID sourceAccountId;

    @Column(name = "source_iban", nullable = false, updatable = false, length = 22)
    private String sourceIban;

    @Column(name = "target_account_id", nullable = false, updatable = false)
    private UUID targetAccountId;

    @Column(name = "target_iban", nullable = false, updatable = false, length = 22)
    private String targetIban;

    @Column(name = "amount", nullable = false, updatable = false, precision = 19, scale = 2)
    private BigDecimal amount;

    @Column(name = "currency", nullable = false, updatable = false, length = 3)
    private String currency;

    @Column(name = "executed_at", nullable = false, updatable = false)
    private Instant executedAt;

    @Column(name = "idempotency_key", nullable = false, updatable = false)
    private UUID idempotencyKey;

    /** Required by JPA; not for application code. */
    protected TransferJpaEntity() {
    }

    public TransferJpaEntity(UUID id, UUID sourceAccountId, String sourceIban, UUID targetAccountId,
            String targetIban, BigDecimal amount, String currency, Instant executedAt, UUID idempotencyKey) {
        this.id = Objects.requireNonNull(id, "id must not be null");
        this.sourceAccountId = Objects.requireNonNull(sourceAccountId, "sourceAccountId must not be null");
        this.sourceIban = Objects.requireNonNull(sourceIban, "sourceIban must not be null");
        this.targetAccountId = Objects.requireNonNull(targetAccountId, "targetAccountId must not be null");
        this.targetIban = Objects.requireNonNull(targetIban, "targetIban must not be null");
        this.amount = Objects.requireNonNull(amount, "amount must not be null");
        this.currency = Objects.requireNonNull(currency, "currency must not be null");
        this.executedAt = Objects.requireNonNull(executedAt, "executedAt must not be null");
        this.idempotencyKey = Objects.requireNonNull(idempotencyKey, "idempotencyKey must not be null");
    }

    @Override
    public UUID getId() {
        return id;
    }

    /** Always {@code true}: transfers are inserted once and never updated. */
    @Override
    public boolean isNew() {
        return true;
    }

    public UUID getSourceAccountId() {
        return sourceAccountId;
    }

    public String getSourceIban() {
        return sourceIban;
    }

    public UUID getTargetAccountId() {
        return targetAccountId;
    }

    public String getTargetIban() {
        return targetIban;
    }

    public BigDecimal getAmount() {
        return amount;
    }

    public String getCurrency() {
        return currency;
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
        return o instanceof TransferJpaEntity other && id != null && id.equals(other.getId());
    }

    @Override
    public int hashCode() {
        return Objects.hashCode(id);
    }

    @Override
    public String toString() {
        return "TransferJpaEntity[id=" + id + "]";
    }
}
