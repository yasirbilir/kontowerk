-- Takes over the balances that existed before the ledger: one OPENING_BALANCE transaction with two
-- entries for every account with money. From here on the ledger explains every balance.
-- Accounts are only read. Older deposits and transfers are not posted, because their amounts are already
-- part of these balances.
--
-- Stop older versions of the application first: they change balances without writing to the ledger.

-- Nobody may change a balance or write to the ledger until this migration is committed; reading is still
-- possible. The order is the same as in the application, accounts before the ledger. The other way round,
-- this migration and a running deposit could wait for each other.
LOCK TABLE account IN SHARE ROW EXCLUSIVE MODE;
LOCK TABLE ledger_transaction IN SHARE ROW EXCLUSIVE MODE;

-- A movement that is already in the ledger is also part of the balance and would be counted twice.
DO $$
BEGIN
    IF EXISTS (SELECT 1 FROM ledger_transaction) THEN
        RAISE EXCEPTION 'opening balances can only be posted to an empty ledger';
    END IF;
END;
$$;

-- The id is calculated from the account id, so an account can never get a second opening balance.
-- now() is the start of this transaction and therefore the same for all accounts.
INSERT INTO ledger_transaction (id, type, posted_at, entry_count)
SELECT md5('opening-balance:' || id)::uuid, 'OPENING_BALANCE', now(), 2
FROM account
WHERE balance_amount > 0;

INSERT INTO ledger_entry (transaction_id, line_no, ledger_account, account_id, direction, amount, currency)
SELECT md5('opening-balance:' || id)::uuid, 1, 'OPENING_BALANCE', NULL, 'DEBIT', balance_amount, balance_currency
FROM account
WHERE balance_amount > 0
UNION ALL
SELECT md5('opening-balance:' || id)::uuid, 2, 'CUSTOMER_DEPOSITS', id, 'CREDIT', balance_amount, balance_currency
FROM account
WHERE balance_amount > 0;
