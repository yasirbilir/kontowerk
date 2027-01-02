package de.kontower.kontower.account.domain;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Currency;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * Double-entry record of one movement of money. It never changes; a mistake would be corrected by
 * another transaction in the opposite direction.
 * <p>
 * The entries are in one currency and balanced: the total of all debits equals the total of all credits.
 * New transactions are made with {@link #transfer}, {@link #deposit} and {@link #openingBalance}, which
 * know the correct accounts and directions. The constructor checks the general rules and is also meant
 * for restoring stored transactions.
 * <p>
 * As in {@link Transfer}, {@code postedAt} is cut to microseconds, the precision PostgreSQL stores.
 *
 * @param transferId  the {@link Transfer} for {@code TRANSFER}, otherwise null
 * @param depositId   the {@link Deposit} for {@code DEPOSIT}, otherwise null
 * @param initiatedBy the user who started it; null for {@code OPENING_BALANCE}, which no user starts
 */
public record LedgerTransaction(UUID id, LedgerTransactionType type, UUID transferId, UUID depositId,
        UUID initiatedBy, Instant postedAt, List<LedgerEntry> entries) {

    public LedgerTransaction {
        Objects.requireNonNull(id, "id must not be null");
        Objects.requireNonNull(type, "type must not be null");
        Objects.requireNonNull(postedAt, "postedAt must not be null");
        Objects.requireNonNull(entries, "entries must not be null");
        requireIdOnlyFor(LedgerTransactionType.TRANSFER, type, transferId, "transferId");
        requireIdOnlyFor(LedgerTransactionType.DEPOSIT, type, depositId, "depositId");
        if (initiatedBy == null && type != LedgerTransactionType.OPENING_BALANCE) {
            throw new IllegalArgumentException(type + " must have initiatedBy");
        }
        if (initiatedBy != null && type == LedgerTransactionType.OPENING_BALANCE) {
            throw new IllegalArgumentException(type + " must not have initiatedBy");
        }
        entries = List.copyOf(entries);
        requireBalanced(entries);
        postedAt = postedAt.truncatedTo(ChronoUnit.MICROS);
    }

    /** The money leaves the source account (debit) and arrives at the target account (credit). */
    public static LedgerTransaction transfer(UUID id, Transfer transfer, UUID initiatedBy) {
        Objects.requireNonNull(transfer, "transfer must not be null");
        return new LedgerTransaction(id, LedgerTransactionType.TRANSFER, transfer.id(), null, initiatedBy,
                transfer.executedAt(), List.of(
                        LedgerEntry.debit(LedgerAccount.customerDeposits(transfer.sourceAccountId()), transfer.amount()),
                        LedgerEntry.credit(LedgerAccount.customerDeposits(transfer.targetAccountId()), transfer.amount())));
    }

    /** The bank receives cash (debit) and owes it to the customer (credit). */
    public static LedgerTransaction deposit(UUID id, Deposit deposit, UUID initiatedBy) {
        Objects.requireNonNull(deposit, "deposit must not be null");
        return new LedgerTransaction(id, LedgerTransactionType.DEPOSIT, null, deposit.id(), initiatedBy,
                deposit.executedAt(), List.of(
                        LedgerEntry.debit(LedgerAccount.COUNTER_CASH, deposit.amount()),
                        LedgerEntry.credit(LedgerAccount.customerDeposits(deposit.accountId()), deposit.amount())));
    }

    /**
     * Takes over the balance that an account had before the ledger existed. No user started it. An account
     * with a zero balance needs no opening balance, so zero is rejected.
     */
    public static LedgerTransaction openingBalance(UUID id, UUID accountId, Money balance, Instant postedAt) {
        return new LedgerTransaction(id, LedgerTransactionType.OPENING_BALANCE, null, null, null,
                postedAt, List.of(
                        LedgerEntry.debit(LedgerAccount.OPENING_BALANCE, balance),
                        LedgerEntry.credit(LedgerAccount.customerDeposits(accountId), balance)));
    }

    private static void requireIdOnlyFor(
            LedgerTransactionType owner, LedgerTransactionType type, UUID referencedId, String name) {
        if (type == owner && referencedId == null) {
            throw new IllegalArgumentException(type + " must have a " + name);
        }
        if (type != owner && referencedId != null) {
            throw new IllegalArgumentException(type + " must not have a " + name);
        }
    }

    private static void requireBalanced(List<LedgerEntry> entries) {
        if (entries.size() < 2) {
            throw new IllegalArgumentException("a ledger transaction must have at least two entries");
        }
        Currency currency = entries.getFirst().amount().currency();
        if (entries.stream().anyMatch(entry -> !entry.amount().currency().equals(currency))) {
            throw new IllegalArgumentException("all entries must have the same currency");
        }
        Money debits = total(entries, EntryDirection.DEBIT);
        Money credits = total(entries, EntryDirection.CREDIT);
        if (!debits.equals(credits)) {
            throw new IllegalArgumentException("debits and credits must be equal: "
                    + debits.amount().toPlainString() + " vs " + credits.amount().toPlainString());
        }
    }

    /** Every amount is positive, so a total exists exactly if there is an entry with this direction. */
    private static Money total(List<LedgerEntry> entries, EntryDirection direction) {
        return entries.stream()
                .filter(entry -> entry.direction() == direction)
                .map(LedgerEntry::amount)
                .reduce(Money::add)
                .orElseThrow(() -> new IllegalArgumentException(
                        "a ledger transaction must have at least one " + direction + " entry"));
    }
}
