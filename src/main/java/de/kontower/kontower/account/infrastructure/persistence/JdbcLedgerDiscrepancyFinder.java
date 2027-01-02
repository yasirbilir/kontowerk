package de.kontower.kontower.account.infrastructure.persistence;

import de.kontower.kontower.account.application.LedgerDiscrepancy;
import de.kontower.kontower.account.application.LedgerDiscrepancyFinder;
import de.kontower.kontower.account.application.ReconciliationReport;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import org.springframework.jdbc.core.simple.JdbcClient;

/**
 * PostgreSQL implementation of the {@link LedgerDiscrepancyFinder} port.
 * <p>
 * <b>Everything is one single statement, and must stay one.</b> A statement sees all tables as they were
 * when it started, and a balance is always committed together with its ledger entries. With two statements,
 * a deposit that is committed between them would be reported as a discrepancy. No locks are needed.
 */
class JdbcLedgerDiscrepancyFinder implements LedgerDiscrepancyFinder {

    private static final String FIND = """
            WITH posting AS (
                SELECT transaction_id,
                       count(*) AS entry_count,
                       count(DISTINCT currency) AS currencies,
                       coalesce(sum(amount) FILTER (WHERE direction = 'DEBIT'), 0.00) AS debits,
                       coalesce(sum(amount) FILTER (WHERE direction = 'CREDIT'), 0.00) AS credits,
                       string_agg(direction || ' ' || ledger_account || coalesce(' ' || account_id, '')
                                  || ' ' || amount || ' ' || currency, ', ' ORDER BY direction DESC, line_no) AS entries
                FROM ledger_entry
                GROUP BY transaction_id
            ),
            -- Every deposit and transfer that must be in the ledger, with the entries it must have there.
            movement AS (
                SELECT 'DEPOSIT' AS type, d.id, t.id AS transaction_id,
                       'DEBIT COUNTER_CASH ' || d.amount || ' ' || d.currency
                       || ', CREDIT CUSTOMER_DEPOSITS ' || d.account_id || ' ' || d.amount || ' ' || d.currency AS expected
                FROM deposit d
                LEFT JOIN ledger_transaction t ON t.deposit_id = d.id
                WHERE t.id IS NOT NULL
                   OR NOT EXISTS (SELECT 1 FROM ledger_legacy_record l WHERE l.deposit_id = d.id)
                UNION ALL
                SELECT 'TRANSFER', r.id, t.id,
                       'DEBIT CUSTOMER_DEPOSITS ' || r.source_account_id || ' ' || r.amount || ' ' || r.currency
                       || ', CREDIT CUSTOMER_DEPOSITS ' || r.target_account_id || ' ' || r.amount || ' ' || r.currency
                FROM transfer r
                LEFT JOIN ledger_transaction t ON t.transfer_id = r.id
                WHERE t.id IS NOT NULL
                   OR NOT EXISTS (SELECT 1 FROM ledger_legacy_record l WHERE l.transfer_id = r.id)
            ),
            discrepancy AS (
                -- Entries in another currency cannot be added up; they are reported separately.
                SELECT 'BALANCE' AS type, a.id,
                       coalesce(e.balance, 0.00) || ' ' || a.balance_currency AS expected,
                       a.balance_amount || ' ' || a.balance_currency AS actual
                FROM account a
                LEFT JOIN (
                    SELECT account_id, currency,
                           sum(CASE direction WHEN 'CREDIT' THEN amount ELSE -amount END) AS balance
                    FROM ledger_entry
                    GROUP BY account_id, currency
                ) e ON e.account_id = a.id AND e.currency = a.balance_currency
                WHERE a.balance_amount <> coalesce(e.balance, 0.00)
                UNION ALL
                SELECT DISTINCT 'CURRENCY', a.id, a.balance_currency, e.currency
                FROM account a
                JOIN ledger_entry e ON e.account_id = a.id
                WHERE e.currency <> a.balance_currency
                UNION ALL
                SELECT CASE WHEN m.transaction_id IS NULL THEN 'MISSING_' || m.type ELSE m.type END,
                       m.id, m.expected,
                       CASE WHEN m.transaction_id IS NULL THEN 'no ledger transaction'
                            ELSE coalesce(p.entries, 'no entries') END
                FROM movement m
                LEFT JOIN posting p ON p.transaction_id = m.transaction_id
                WHERE p.entries IS DISTINCT FROM m.expected
                UNION ALL
                SELECT 'LEDGER_TRANSACTION', t.id,
                       t.entry_count || ' entries in 1 currency with equal debits and credits',
                       coalesce(p.entry_count, 0) || ' entries in ' || coalesce(p.currencies, 0) || ' currencies, debits '
                       || coalesce(p.debits, 0.00) || ', credits ' || coalesce(p.credits, 0.00)
                FROM ledger_transaction t
                LEFT JOIN posting p ON p.transaction_id = t.id
                WHERE p.transaction_id IS NULL
                   OR p.entry_count <> t.entry_count OR p.currencies <> 1 OR p.debits <> p.credits
            )
            SELECT type, id, expected, actual, count(*) OVER () AS total
            FROM discrepancy
            ORDER BY type, id, actual
            LIMIT :limit""";

    private final JdbcClient jdbc;

    JdbcLedgerDiscrepancyFinder(JdbcClient jdbc) {
        this.jdbc = Objects.requireNonNull(jdbc, "jdbc must not be null");
    }

    @Override
    public ReconciliationReport find(int limit) {
        if (limit < 1) {
            throw new IllegalArgumentException("limit must be at least 1");
        }
        // Every row contains the total; without a row there is no discrepancy.
        AtomicLong total = new AtomicLong();
        List<LedgerDiscrepancy> discrepancies = new ArrayList<>();
        jdbc.sql(FIND).param("limit", limit).query(row -> {
            total.set(row.getLong("total"));
            discrepancies.add(new LedgerDiscrepancy(
                    LedgerDiscrepancy.Type.valueOf(row.getString("type")),
                    row.getObject("id", UUID.class),
                    row.getString("expected"),
                    row.getString("actual")));
        });
        return new ReconciliationReport(total.get(), discrepancies);
    }
}
