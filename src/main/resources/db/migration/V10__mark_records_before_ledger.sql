-- Deposits and transfers that are not in the ledger on purpose, because they were made before it existed.
-- Their amounts are part of the opening balances (V9). Every other deposit or transfer without a ledger
-- transaction is an error, which the reconciliation reports.
--
-- The ids are stored, not a date: executed_at comes from the clock of the application, and a deposit that
-- was committed while V9 was waiting is later than the start of V9 although its amount is included.

-- The foreign keys make this migration wait for running deposits and transfers, and new ones wait until it is
-- committed. A record and its ledger transaction are always committed together, so none is seen without it.
CREATE TABLE ledger_legacy_record (
    deposit_id  UUID,
    transfer_id UUID,

    CONSTRAINT fk_ledger_legacy_record_deposit  FOREIGN KEY (deposit_id) REFERENCES deposit (id),
    CONSTRAINT fk_ledger_legacy_record_transfer FOREIGN KEY (transfer_id) REFERENCES transfer (id),
    -- NULL values never conflict.
    CONSTRAINT uk_ledger_legacy_record_deposit  UNIQUE (deposit_id),
    CONSTRAINT uk_ledger_legacy_record_transfer UNIQUE (transfer_id),
    CONSTRAINT ck_ledger_legacy_record_one_id   CHECK (num_nonnulls(deposit_id, transfer_id) = 1)
);

INSERT INTO ledger_legacy_record (deposit_id)
SELECT d.id FROM deposit d
WHERE NOT EXISTS (SELECT 1 FROM ledger_transaction t WHERE t.deposit_id = d.id);

INSERT INTO ledger_legacy_record (transfer_id)
SELECT r.id FROM transfer r
WHERE NOT EXISTS (SELECT 1 FROM ledger_transaction t WHERE t.transfer_id = r.id);

-- The list is complete now. A row added later would hide a missing ledger transaction. As in V8, this
-- protects against mistakes, not against the owner of the table.
CREATE TRIGGER tr_ledger_legacy_record_immutable
    BEFORE INSERT OR UPDATE OR DELETE OR TRUNCATE ON ledger_legacy_record
    FOR EACH STATEMENT EXECUTE FUNCTION reject_ledger_change();
