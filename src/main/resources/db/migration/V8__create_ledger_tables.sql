-- Double-entry ledger (account.domain.LedgerTransaction with its LedgerEntry lines).
-- Every movement of money is one transaction with at least two entries in one currency, whose debits
-- and credits are equal. Rows are only inserted: a mistake is corrected by another transaction.
-- No rows are written by this migration.

CREATE TABLE ledger_transaction (
    id           UUID                     NOT NULL,
    type         VARCHAR(16)              NOT NULL,
    transfer_id  UUID,
    deposit_id   UUID,
    -- User who started it. No foreign key: the account module does not depend on the identity module.
    initiated_by UUID,
    posted_at    TIMESTAMP WITH TIME ZONE NOT NULL,
    -- Number of entries. Without it, balanced entries could be added to an old transaction.
    entry_count  INTEGER                  NOT NULL,

    CONSTRAINT pk_ledger_transaction             PRIMARY KEY (id),
    CONSTRAINT fk_ledger_transaction_transfer    FOREIGN KEY (transfer_id) REFERENCES transfer (id),
    CONSTRAINT fk_ledger_transaction_deposit     FOREIGN KEY (deposit_id) REFERENCES deposit (id),
    -- No transfer or deposit is posted twice. NULL values never conflict.
    CONSTRAINT uk_ledger_transaction_transfer    UNIQUE (transfer_id),
    CONSTRAINT uk_ledger_transaction_deposit     UNIQUE (deposit_id),
    CONSTRAINT ck_ledger_transaction_type        CHECK (type IN ('TRANSFER', 'DEPOSIT', 'OPENING_BALANCE')),
    CONSTRAINT ck_ledger_transaction_transfer    CHECK ((type = 'TRANSFER') = (transfer_id IS NOT NULL)),
    CONSTRAINT ck_ledger_transaction_deposit     CHECK ((type = 'DEPOSIT') = (deposit_id IS NOT NULL)),
    CONSTRAINT ck_ledger_transaction_initiator   CHECK ((type = 'OPENING_BALANCE') = (initiated_by IS NULL)),
    CONSTRAINT ck_ledger_transaction_entry_count CHECK (entry_count >= 2)
);

CREATE TABLE ledger_entry (
    transaction_id UUID          NOT NULL,
    line_no        INTEGER       NOT NULL,
    ledger_account VARCHAR(32)   NOT NULL,
    account_id     UUID,
    direction      VARCHAR(6)    NOT NULL,
    amount         NUMERIC(19,2) NOT NULL,
    currency       VARCHAR(3)    NOT NULL,

    CONSTRAINT pk_ledger_entry                 PRIMARY KEY (transaction_id, line_no),
    CONSTRAINT fk_ledger_entry_transaction     FOREIGN KEY (transaction_id) REFERENCES ledger_transaction (id),
    CONSTRAINT fk_ledger_entry_account         FOREIGN KEY (account_id) REFERENCES account (id),
    CONSTRAINT ck_ledger_entry_line_no         CHECK (line_no >= 1),
    CONSTRAINT ck_ledger_entry_ledger_account  CHECK (
        ledger_account IN ('CUSTOMER_DEPOSITS', 'COUNTER_CASH', 'OPENING_BALANCE')),
    -- Only customer money belongs to an account; the other two are technical accounts of the bank.
    CONSTRAINT ck_ledger_entry_account_id      CHECK (
        (ledger_account = 'CUSTOMER_DEPOSITS') = (account_id IS NOT NULL)),
    CONSTRAINT ck_ledger_entry_direction       CHECK (direction IN ('DEBIT', 'CREDIT')),
    CONSTRAINT ck_ledger_entry_amount_positive CHECK (amount > 0),
    CONSTRAINT ck_ledger_entry_currency_format CHECK (currency ~ '^[A-Z]{3}$')
);

-- All entries of one account, to compare them with its balance.
CREATE INDEX ix_ledger_entry_account ON ledger_entry (account_id) WHERE account_id IS NOT NULL;

-- Rules about several rows, which a CHECK constraint cannot express. The triggers are deferred to the
-- commit, because the rows are inserted one after another and are incomplete until the last one.
-- Both tables need one: a transaction without entries would not fire a trigger on ledger_entry, and an
-- entry added later would not fire one on ledger_transaction.
-- Every amount is positive, so entries of only one direction are never balanced.
-- SET search_path: at commit the tables of this schema are checked, whatever the session has set.

CREATE FUNCTION check_ledger_transaction() RETURNS trigger
    LANGUAGE plpgsql
    SET search_path FROM CURRENT
AS $$
DECLARE
    checked_id     UUID;
    expected_count INTEGER;
    actual_count   INTEGER;
    currencies     INTEGER;
    debits         NUMERIC;
    credits        NUMERIC;
BEGIN
    IF TG_TABLE_NAME = 'ledger_transaction' THEN
        checked_id := NEW.id;
    ELSE
        checked_id := NEW.transaction_id;
    END IF;

    SELECT entry_count INTO expected_count FROM ledger_transaction WHERE id = checked_id;
    SELECT count(*), count(DISTINCT currency),
           coalesce(sum(amount) FILTER (WHERE direction = 'DEBIT'), 0),
           coalesce(sum(amount) FILTER (WHERE direction = 'CREDIT'), 0)
        INTO actual_count, currencies, debits, credits
        FROM ledger_entry WHERE transaction_id = checked_id;

    IF actual_count <> expected_count THEN
        RAISE EXCEPTION 'ledger transaction % has % entries instead of %', checked_id, actual_count, expected_count
            USING ERRCODE = 'check_violation', CONSTRAINT = 'ct_ledger_entry_count';
    END IF;
    IF currencies <> 1 THEN
        RAISE EXCEPTION 'ledger transaction % has entries in % currencies', checked_id, currencies
            USING ERRCODE = 'check_violation', CONSTRAINT = 'ct_ledger_single_currency';
    END IF;
    IF debits <> credits THEN
        RAISE EXCEPTION 'ledger transaction % is not balanced: debits %, credits %', checked_id, debits, credits
            USING ERRCODE = 'check_violation', CONSTRAINT = 'ct_ledger_balanced';
    END IF;
    RETURN NULL;
END;
$$;

CREATE CONSTRAINT TRIGGER ct_ledger_transaction_complete
    AFTER INSERT ON ledger_transaction DEFERRABLE INITIALLY DEFERRED
    FOR EACH ROW EXECUTE FUNCTION check_ledger_transaction();

CREATE CONSTRAINT TRIGGER ct_ledger_entry_complete
    AFTER INSERT ON ledger_entry DEFERRABLE INITIALLY DEFERRED
    FOR EACH ROW EXECUTE FUNCTION check_ledger_transaction();

-- Stored rows never change. The triggers run once per statement, before it does anything; only such
-- triggers also see TRUNCATE. They protect against mistakes, not against the owner of the tables, who can
-- disable them.

CREATE FUNCTION reject_ledger_change() RETURNS trigger
    LANGUAGE plpgsql
AS $$
BEGIN
    RAISE EXCEPTION '% is not allowed: rows of % never change', TG_OP, TG_TABLE_NAME
        USING ERRCODE = 'restrict_violation';
END;
$$;

CREATE TRIGGER tr_ledger_transaction_immutable
    BEFORE UPDATE OR DELETE OR TRUNCATE ON ledger_transaction
    FOR EACH STATEMENT EXECUTE FUNCTION reject_ledger_change();

CREATE TRIGGER tr_ledger_entry_immutable
    BEFORE UPDATE OR DELETE OR TRUNCATE ON ledger_entry
    FOR EACH STATEMENT EXECUTE FUNCTION reject_ledger_change();
