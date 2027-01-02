# Ledger reconciliation

The balance of an account and its history are stored separately: `account.balance_amount` is the current
balance, the [ledger](../README.md#ledger) says how it came about. The application always writes both in one
transaction, so they should never differ. The reconciliation checks whether this is really true, and also
finds changes that did not come from the application, for example a balance that was corrected with SQL.

**It only reports.** It never corrects anything, because only a person can find out which side is wrong.

## How it works

```mermaid
flowchart LR
    job["LedgerReconciliationJob<br/>at startup, then every 24 hours"] --> service["ReconcileLedgerService<br/>read-only transaction"]
    service --> port["LedgerDiscrepancyFinder<br/>port"]
    port -. implemented by .-> adapter["JdbcLedgerDiscrepancyFinder<br/>one SQL statement"]
    adapter --> db[(PostgreSQL)]
    job --> log[log]
```

The result is a `ReconciliationReport`: the number of all discrepancies and the first 100 of them. Each
`LedgerDiscrepancy` has a type, an id, and the expected and actual value.

## The six checks

| Check | What must be true | Reported as | The id is |
|---|---|---|---|
| Balance | the balance is the sum of the `CREDIT` entries minus the sum of the `DEBIT` entries of the account; without entries it is zero | `BALANCE` | the account |
| Currency | all entries of an account have the currency of the account | `CURRENCY` | the account |
| Deposit | the ledger transaction has exactly two entries: `DEBIT COUNTER_CASH` and `CREDIT` the account, both with the amount and currency of the deposit | `DEPOSIT` | the deposit |
| Transfer | the same with `DEBIT` the source account and `CREDIT` the target account | `TRANSFER` | the transfer |
| Missing posting | every deposit and transfer has a ledger transaction, except [older ones](#records-from-before-the-ledger) | `MISSING_DEPOSIT`, `MISSING_TRANSFER` | the deposit or transfer |
| Ledger transaction | it has all its entries, in one currency, and its debits equal its credits | `LEDGER_TRANSACTION` | the ledger transaction |

Accounts are checked in every status, also `FROZEN` and `CLOSED`. For `BALANCE`, *expected* is the value of
the ledger and *actual* is the stored balance. Entries in another currency are not added to the balance; they
are only reported as `CURRENCY`.

The database already rejects an unbalanced ledger transaction. The last check finds one that was made while
the triggers were disabled. One mistake can be reported by several checks.

## Records from before the ledger

Deposits and transfers that are older than the ledger are not in it on purpose: their amounts are part of the
opening balances of migration `V9`. They must not be reported as missing.

Migration `V10` therefore stores their **ids** in the table `ledger_legacy_record`: every deposit and transfer
that has no ledger transaction at that moment. Afterwards the table is closed; triggers reject every `INSERT`,
`UPDATE`, `DELETE` and `TRUNCATE`.

A date would be simpler, but not reliable:

- If every balance was zero, `V9` posted no opening balance, so the ledger contains no date at all.
- A deposit that was committed while `V9` was waiting for its lock is later than the start of `V9`, although its
  amount is part of the opening balance.
- `executed_at` comes from the clock of the application, the time of a migration from the clock of the database.

While `V10` runs, new deposits and transfers wait.

## When it runs

Only in the `postgres` profile. In memory, nothing can change a balance without the ledger.

- It runs once when the application starts, in its own thread. The application does not wait for it.
- The next check starts 24 hours after the last one has ended, so two checks never overlap.
- **Every application instance runs its own check.** With three instances there are three reports a day, and the
  same discrepancy can be logged three times. This is harmless, because the check only reads.

`kontower.ledger-reconciliation.enabled=false` (environment variable
`KONTOWER_LEDGERRECONCILIATION_ENABLED=false`) switches it off.

## Log

| Situation | Level | Lines |
|---|---|---|
| no discrepancy | `INFO` | one |
| discrepancies | `ERROR` | one with the total, then one for each listed discrepancy |
| the check itself failed | `ERROR` | one with the exception |

```text
INFO  Ledger reconciliation found no discrepancies.

ERROR Ledger reconciliation found 1 discrepancies, 1 of them are listed.
ERROR Ledger discrepancy BALANCE 00000000-0000-0000-0000-000000000011: expected [0.00 EUR], actual [5.00 EUR]

ERROR Ledger reconciliation failed. The next one is in 24 hours.
```

The application keeps running in every case. The discrepancies contain ids and amounts, but no names and no IBANs.

### What to do about a discrepancy

1. Find the record with the id, and its entries in `ledger_transaction` and `ledger_entry`.
2. Find out which side is wrong, and why. Do not change anything before that.
3. Never change the ledger. If it is wrong, it is corrected by another transaction in the opposite direction;
   there is no use case for this yet.
4. Restart the application to check again immediately.

## Read-only

The check runs in a read-only transaction. PostgreSQL rejects every `INSERT`, `UPDATE`, `DELETE` and
`TRUNCATE` in it, and also row locks such as `SELECT ... FOR UPDATE`. The guarantee comes from the transaction,
not from the rights of the database user, who may write.

## Deposits and transfers at the same time

The check needs no locks and does not block deposits or transfers. All six checks are **one single SQL
statement**. PostgreSQL shows a statement all tables as they were when it started, and a balance is always
committed together with its ledger entries. So it sees a deposit completely or not at all.

With two statements, a deposit that is committed between them would be reported although nothing is wrong. An
integration test makes deposits and transfers in parallel while it compares again and again, and expects no
discrepancy.

## Known limitations

- **Only in the log:** there is no endpoint and no notification. Somebody has to read the log.
- **Up to 24 hours late:** a discrepancy is found by the next check, and a failed check is not repeated earlier.
- **At most 100 discrepancies are listed.** The total counts all of them.
- **Everything is read every time.** This is simple and complete, but takes longer as the ledger grows.
- **Records between `V9` and `V10`:** a deposit or transfer without a ledger transaction from this time would be
  taken for an older one. If it changed a balance, the balance check still finds it. Normally both migrations
  run together.
- **Not against the owner of the tables:** somebody who can disable the triggers can also change the balance and
  the ledger so that they match.
- **The cash is simulated:** `COUNTER_CASH` is not compared with real cash.
