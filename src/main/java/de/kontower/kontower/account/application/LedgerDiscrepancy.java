package de.kontower.kontower.account.application;

import java.util.Objects;
import java.util.UUID;

/**
 * One difference between the ledger and the other records, found by {@link ReconcileLedgerService}.
 * <p>
 * {@code expected} and {@code actual} are descriptions for a person who investigates it, for example
 * {@code 5.00 EUR}. They contain ids and amounts, but no names and no IBANs, so they can be logged.
 *
 * @param id what {@code type} is about: an account, a deposit, a transfer or a ledger transaction
 */
public record LedgerDiscrepancy(Type type, UUID id, String expected, String actual) {

    public enum Type {
        /** The balance of the account (actual) is not the sum of its ledger entries (expected). */
        BALANCE,
        /** The account has ledger entries in another currency than its own. */
        CURRENCY,
        /** The ledger transaction of the deposit has other entries than the deposit requires. */
        DEPOSIT,
        /** The ledger transaction of the transfer has other entries than the transfer requires. */
        TRANSFER,
        /** The deposit has no ledger transaction, although it was made after the ledger was introduced. */
        MISSING_DEPOSIT,
        /** The transfer has no ledger transaction, although it was made after the ledger was introduced. */
        MISSING_TRANSFER,
        /** The entries of the ledger transaction are incomplete, unbalanced or in several currencies. */
        LEDGER_TRANSACTION
    }

    public LedgerDiscrepancy {
        Objects.requireNonNull(type, "type must not be null");
        Objects.requireNonNull(id, "id must not be null");
        Objects.requireNonNull(expected, "expected must not be null");
        Objects.requireNonNull(actual, "actual must not be null");
    }
}
