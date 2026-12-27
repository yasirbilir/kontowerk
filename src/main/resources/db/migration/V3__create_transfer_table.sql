-- Completed transfers between two KontoWerk accounts (account.domain.Transfer).
-- Rows are only inserted, in the same transaction as the two balance updates. Failed transfers
-- are not stored. The IBANs are copied because they never change and the history shows them.
-- The CHECK constraints mirror the domain invariants so that direct SQL cannot violate them.

CREATE TABLE transfer (
    id                UUID                     NOT NULL,
    source_account_id UUID                     NOT NULL,
    source_iban       VARCHAR(22)              NOT NULL,
    target_account_id UUID                     NOT NULL,
    target_iban       VARCHAR(22)              NOT NULL,
    amount            NUMERIC(19,2)            NOT NULL,
    currency          VARCHAR(3)               NOT NULL,
    executed_at       TIMESTAMP WITH TIME ZONE NOT NULL,
    idempotency_key   UUID                     NOT NULL,

    CONSTRAINT pk_transfer                 PRIMARY KEY (id),
    CONSTRAINT fk_transfer_source          FOREIGN KEY (source_account_id) REFERENCES account (id),
    CONSTRAINT fk_transfer_target          FOREIGN KEY (target_account_id) REFERENCES account (id),
    CONSTRAINT uk_transfer_idempotency     UNIQUE (source_account_id, idempotency_key),
    CONSTRAINT ck_transfer_amount_positive CHECK (amount > 0),
    CONSTRAINT ck_transfer_not_self        CHECK (source_account_id <> target_account_id),
    CONSTRAINT ck_transfer_currency_format CHECK (currency ~ '^[A-Z]{3}$')
);

-- History of one account, newest first: outgoing and incoming transfers.
CREATE INDEX ix_transfer_source ON transfer (source_account_id, executed_at DESC);
CREATE INDEX ix_transfer_target ON transfer (target_account_id, executed_at DESC);
