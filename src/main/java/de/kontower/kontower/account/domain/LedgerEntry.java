package de.kontower.kontower.account.domain;

import java.util.Objects;

/** One line of a {@link LedgerTransaction}: a positive amount on one side of one ledger account. */
public record LedgerEntry(LedgerAccount account, EntryDirection direction, Money amount) {

    public LedgerEntry {
        Objects.requireNonNull(account, "account must not be null");
        Objects.requireNonNull(direction, "direction must not be null");
        Objects.requireNonNull(amount, "amount must not be null");
        // A negative amount cannot exist: Money itself rejects it.
        if (amount.amount().signum() == 0) {
            throw new IllegalArgumentException("amount must be positive");
        }
    }

    public static LedgerEntry debit(LedgerAccount account, Money amount) {
        return new LedgerEntry(account, EntryDirection.DEBIT, amount);
    }

    public static LedgerEntry credit(LedgerAccount account, Money amount) {
        return new LedgerEntry(account, EntryDirection.CREDIT, amount);
    }
}
