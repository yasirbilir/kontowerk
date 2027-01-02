package de.kontower.kontower.account.infrastructure.persistence;

import de.kontower.kontower.account.domain.EntryDirection;
import de.kontower.kontower.account.domain.LedgerAccount;
import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import java.math.BigDecimal;
import java.util.Objects;
import java.util.UUID;

/**
 * JPA mapping of one {@code ledger_entry} row. An entry exists only as part of its
 * {@link LedgerTransactionJpaEntity}, which also owns the columns {@code transaction_id} and
 * {@code line_no}; therefore it is an embeddable and not an entity with its own id.
 */
@Embeddable
public class LedgerEntryJpaEmbeddable {

    @Enumerated(EnumType.STRING)
    @Column(name = "ledger_account", nullable = false, updatable = false, length = 32)
    private LedgerAccount.Type ledgerAccount;

    /** Only for {@code CUSTOMER_DEPOSITS}, otherwise null. */
    @Column(name = "account_id", updatable = false)
    private UUID accountId;

    @Enumerated(EnumType.STRING)
    @Column(name = "direction", nullable = false, updatable = false, length = 6)
    private EntryDirection direction;

    @Column(name = "amount", nullable = false, updatable = false, precision = 19, scale = 2)
    private BigDecimal amount;

    @Column(name = "currency", nullable = false, updatable = false, length = 3)
    private String currency;

    /** Required by JPA; not for application code. */
    protected LedgerEntryJpaEmbeddable() {
    }

    public LedgerEntryJpaEmbeddable(LedgerAccount.Type ledgerAccount, UUID accountId, EntryDirection direction,
            BigDecimal amount, String currency) {
        this.ledgerAccount = Objects.requireNonNull(ledgerAccount, "ledgerAccount must not be null");
        this.accountId = accountId;
        this.direction = Objects.requireNonNull(direction, "direction must not be null");
        this.amount = Objects.requireNonNull(amount, "amount must not be null");
        this.currency = Objects.requireNonNull(currency, "currency must not be null");
    }

    public LedgerAccount.Type getLedgerAccount() {
        return ledgerAccount;
    }

    public UUID getAccountId() {
        return accountId;
    }

    public EntryDirection getDirection() {
        return direction;
    }

    public BigDecimal getAmount() {
        return amount;
    }

    public String getCurrency() {
        return currency;
    }
}
