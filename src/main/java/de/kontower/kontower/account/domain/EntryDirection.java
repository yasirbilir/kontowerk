package de.kontower.kontower.account.domain;

/**
 * Side of a {@link LedgerEntry}. Amounts are always positive; only the direction tells how an entry
 * changes an account.
 * <p>
 * Money in a customer account is a debt of the bank. Therefore {@code CREDIT} increases the balance of
 * a customer and {@code DEBIT} decreases it.
 */
public enum EntryDirection {
    DEBIT,
    CREDIT
}
