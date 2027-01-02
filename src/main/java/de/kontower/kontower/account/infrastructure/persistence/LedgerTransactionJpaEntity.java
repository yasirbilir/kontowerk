package de.kontower.kontower.account.infrastructure.persistence;

import de.kontower.kontower.account.domain.LedgerTransactionType;
import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.OrderColumn;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import org.hibernate.annotations.ListIndexBase;
import org.springframework.data.domain.Persistable;

/**
 * JPA mapping of the {@code ledger_transaction} table and its {@code ledger_entry} rows (Flyway
 * migration {@code V8__create_ledger_tables.sql}).
 * <p>
 * Like {@link TransferJpaEntity}, rows are only inserted: there is no {@code @Version}, every column is
 * {@code updatable = false}, and {@link #isNew()} always says yes. The entries are stored and loaded
 * together with their transaction, in the order of {@code line_no}. They are loaded eagerly, because a
 * transaction without its entries has no meaning.
 */
@Entity
@Table(name = "ledger_transaction")
public class LedgerTransactionJpaEntity implements Persistable<UUID> {

    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Enumerated(EnumType.STRING)
    @Column(name = "type", nullable = false, updatable = false, length = 16)
    private LedgerTransactionType type;

    /** Only the id, without a JPA relation, like every reference to another table in this module. */
    @Column(name = "transfer_id", updatable = false)
    private UUID transferId;

    @Column(name = "deposit_id", updatable = false)
    private UUID depositId;

    @Column(name = "initiated_by", updatable = false)
    private UUID initiatedBy;

    @Column(name = "posted_at", nullable = false, updatable = false)
    private Instant postedAt;

    /** Lets the database find missing and later added entries. */
    @Column(name = "entry_count", nullable = false, updatable = false)
    private int entryCount;

    @ElementCollection(fetch = FetchType.EAGER)
    @CollectionTable(name = "ledger_entry", joinColumns = @JoinColumn(name = "transaction_id", nullable = false))
    @OrderColumn(name = "line_no", nullable = false)
    @ListIndexBase(1)
    private List<LedgerEntryJpaEmbeddable> entries;

    /** Required by JPA; not for application code. */
    protected LedgerTransactionJpaEntity() {
    }

    public LedgerTransactionJpaEntity(UUID id, LedgerTransactionType type, UUID transferId, UUID depositId,
            UUID initiatedBy, Instant postedAt, List<LedgerEntryJpaEmbeddable> entries) {
        this.id = Objects.requireNonNull(id, "id must not be null");
        this.type = Objects.requireNonNull(type, "type must not be null");
        this.transferId = transferId;
        this.depositId = depositId;
        this.initiatedBy = initiatedBy;
        this.postedAt = Objects.requireNonNull(postedAt, "postedAt must not be null");
        this.entries = new ArrayList<>(Objects.requireNonNull(entries, "entries must not be null"));
        this.entryCount = this.entries.size();
    }

    @Override
    public UUID getId() {
        return id;
    }

    /** Always {@code true}: ledger transactions are inserted once and never updated. */
    @Override
    public boolean isNew() {
        return true;
    }

    public LedgerTransactionType getType() {
        return type;
    }

    public UUID getTransferId() {
        return transferId;
    }

    public UUID getDepositId() {
        return depositId;
    }

    public UUID getInitiatedBy() {
        return initiatedBy;
    }

    public Instant getPostedAt() {
        return postedAt;
    }

    public int getEntryCount() {
        return entryCount;
    }

    /** A copy, so that Hibernate never sees a changed list. */
    public List<LedgerEntryJpaEmbeddable> getEntries() {
        return List.copyOf(entries);
    }

    /** Identity is the application-assigned id, which is never null and never changes. */
    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        return o instanceof LedgerTransactionJpaEntity other && id != null && id.equals(other.getId());
    }

    @Override
    public int hashCode() {
        return Objects.hashCode(id);
    }

    @Override
    public String toString() {
        return "LedgerTransactionJpaEntity[id=" + id + "]";
    }
}
