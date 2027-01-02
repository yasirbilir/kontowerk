package de.kontower.kontower.account.domain;

/** Business reason of a {@link LedgerTransaction}. */
public enum LedgerTransactionType {
    /** Money moved between two customer accounts, see {@link Transfer}. */
    TRANSFER,
    /** Cash paid in at the counter, see {@link Deposit}. */
    DEPOSIT,
    /** Balance that an account already had when the ledger was introduced. */
    OPENING_BALANCE
}
