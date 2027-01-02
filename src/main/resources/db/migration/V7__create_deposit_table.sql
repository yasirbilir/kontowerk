-- Completed deposits into KontoWerk accounts (account.domain.Deposit).
-- Rows are only inserted, in the same transaction as the balance update. Rejected deposits are not
-- stored, so their idempotency key can be used again. Deposits made before this migration were not
-- recorded and cannot be reconstructed.
-- balance_after is the balance right after the deposit. It answers a repeated request with the result of
-- the first one and is never updated; the current balance is only in account.balance_amount.
-- The CHECK constraints mirror the domain invariants so that direct SQL cannot violate them.

CREATE TABLE deposit (
    id              UUID                     NOT NULL,
    account_id      UUID                     NOT NULL,
    amount          NUMERIC(19,2)            NOT NULL,
    currency        VARCHAR(3)               NOT NULL,
    balance_after   NUMERIC(19,2)            NOT NULL,
    executed_at     TIMESTAMP WITH TIME ZONE NOT NULL,
    idempotency_key UUID                     NOT NULL,

    CONSTRAINT pk_deposit                 PRIMARY KEY (id),
    CONSTRAINT fk_deposit_account         FOREIGN KEY (account_id) REFERENCES account (id),
    -- Its index also serves lookups by account_id alone.
    CONSTRAINT uk_deposit_idempotency     UNIQUE (account_id, idempotency_key),
    CONSTRAINT ck_deposit_amount_positive CHECK (amount > 0),
    CONSTRAINT ck_deposit_currency_format CHECK (currency ~ '^[A-Z]{3}$'),
    -- The balance before the deposit was not negative.
    CONSTRAINT ck_deposit_balance_after   CHECK (balance_after >= amount)
);
