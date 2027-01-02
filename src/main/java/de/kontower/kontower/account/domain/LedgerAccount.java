package de.kontower.kontower.account.domain;

import java.util.Objects;
import java.util.UUID;

/**
 * Account of the ledger that a {@link LedgerEntry} belongs to: the money of one customer account, or a
 * technical account of the bank.
 *
 * @param accountId the {@link Account} for {@code CUSTOMER_DEPOSITS}, otherwise null
 */
public record LedgerAccount(Type type, UUID accountId) {

    public enum Type {
        /** Money that the bank owes to the owner of one account. */
        CUSTOMER_DEPOSITS,
        /** Cash taken in at the counter. It is simulated and not compared with real cash. */
        COUNTER_CASH,
        /** Counterpart of the balances that existed before the ledger. */
        OPENING_BALANCE
    }

    public static final LedgerAccount COUNTER_CASH = new LedgerAccount(Type.COUNTER_CASH, null);
    public static final LedgerAccount OPENING_BALANCE = new LedgerAccount(Type.OPENING_BALANCE, null);

    public LedgerAccount {
        Objects.requireNonNull(type, "type must not be null");
        if (type == Type.CUSTOMER_DEPOSITS) {
            Objects.requireNonNull(accountId, "accountId must not be null");
        } else if (accountId != null) {
            throw new IllegalArgumentException(type + " must not have an accountId");
        }
    }

    public static LedgerAccount customerDeposits(UUID accountId) {
        return new LedgerAccount(Type.CUSTOMER_DEPOSITS, accountId);
    }
}
