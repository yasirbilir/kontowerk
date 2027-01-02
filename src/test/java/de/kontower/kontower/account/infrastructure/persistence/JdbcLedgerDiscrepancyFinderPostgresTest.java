package de.kontower.kontower.account.infrastructure.persistence;

import static de.kontower.kontower.account.infrastructure.persistence.LedgerTestSchema.A;
import static de.kontower.kontower.account.infrastructure.persistence.LedgerTestSchema.B;
import static de.kontower.kontower.account.infrastructure.persistence.LedgerTestSchema.deposit;
import static de.kontower.kontower.account.infrastructure.persistence.LedgerTestSchema.depositPosting;
import static de.kontower.kontower.account.infrastructure.persistence.LedgerTestSchema.transfer;
import static de.kontower.kontower.account.infrastructure.persistence.LedgerTestSchema.transferPosting;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.kontower.kontower.account.application.LedgerDiscrepancy;
import de.kontower.kontower.account.application.LedgerDiscrepancy.Type;
import de.kontower.kontower.account.application.ReconciliationReport;
import de.kontower.kontower.support.postgres.PostgresIntegrationTest;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.testcontainers.postgresql.PostgreSQLContainer;

/**
 * Every kind of discrepancy, in a {@link LedgerTestSchema} that is correct before the test damages it:
 * records from before the ledger, an opening balance, a deposit and a transfer. A and B have 5.00 EUR each.
 */
@PostgresIntegrationTest
class JdbcLedgerDiscrepancyFinderPostgresTest {

    private static final UUID EMPTY = UUID.fromString("00000000-0000-0000-0000-000000000013");
    private static final String FIVE_INTO_A =
            "DEBIT COUNTER_CASH 5.00 EUR, CREDIT CUSTOMER_DEPOSITS " + A + " 5.00 EUR";
    private static final String FIVE_FROM_A_TO_B =
            "DEBIT CUSTOMER_DEPOSITS " + A + " 5.00 EUR, CREDIT CUSTOMER_DEPOSITS " + B + " 5.00 EUR";

    @Autowired
    private PostgreSQLContainer postgres;

    private final UUID depositId = UUID.randomUUID();
    private final UUID transferId = UUID.randomUUID();
    private LedgerTestSchema schema;
    private JdbcLedgerDiscrepancyFinder finder;

    @BeforeEach
    void createCorrectData() {
        schema = new LedgerTestSchema(postgres);
        finder = new JdbcLedgerDiscrepancyFinder(schema.jdbc);
        schema.insertAccount(EMPTY, "DE77100200309970000003");
        schema.execute(deposit(UUID.randomUUID()), transfer(UUID.randomUUID()),
                "UPDATE account SET balance_amount = 5.00 WHERE id = '" + A + "'");
        schema.migrateTo("10");
        schema.execute(deposit(depositId), depositPosting(depositId), transfer(transferId), transferPosting(transferId),
                "UPDATE account SET balance_amount = 5.00 WHERE id = '" + B + "'");
    }

    @AfterEach
    void dropSchema() {
        schema.drop();
    }

    @Test
    void correctDataHasNoDiscrepancy() {
        assertFound();

        schema.execute("UPDATE account SET status = 'FROZEN' WHERE id = '" + B + "'",
                "UPDATE account SET status = 'CLOSED' WHERE id = '" + EMPTY + "'");
        assertFound();
    }

    // --- accounts ---

    @Test
    void balanceThatDiffersFromTheLedgerIsFound() {
        schema.execute("UPDATE account SET balance_amount = 6.00 WHERE id = '" + A + "'",
                "UPDATE account SET balance_amount = 0.01 WHERE id = '" + EMPTY + "'");

        assertFound(new LedgerDiscrepancy(Type.BALANCE, A, "5.00 EUR", "6.00 EUR"),
                new LedgerDiscrepancy(Type.BALANCE, EMPTY, "0.00 EUR", "0.01 EUR"));
    }

    @Test
    void frozenAndEmptiedAccountsAreCheckedToo() {
        schema.execute("UPDATE account SET status = 'FROZEN', balance_amount = 4.00 WHERE id = '" + A + "'",
                "UPDATE account SET status = 'CLOSED', balance_amount = 0.00 WHERE id = '" + B + "'");

        assertFound(new LedgerDiscrepancy(Type.BALANCE, A, "5.00 EUR", "4.00 EUR"),
                new LedgerDiscrepancy(Type.BALANCE, B, "5.00 EUR", "0.00 EUR"));
    }

    /** Otherwise the same money would be there twice. */
    @Test
    void secondOpeningBalanceIsFound() {
        schema.execute(openingBalance("5.00", "EUR"));

        assertFound(new LedgerDiscrepancy(Type.BALANCE, A, "10.00 EUR", "5.00 EUR"));
    }

    /** Dollars are not added to euros, so the balance itself is still correct. */
    @Test
    void entriesInAnotherCurrencyAreFound() {
        schema.execute(openingBalance("1.00", "USD"), openingBalance("2.00", "USD"));

        assertFound(new LedgerDiscrepancy(Type.CURRENCY, A, "EUR", "USD"));
    }

    // --- deposits and transfers ---

    /** The ledger transaction is balanced and the balances match it, but it does not describe this deposit. */
    @ParameterizedTest
    @ValueSource(strings = {
            "DEBIT COUNTER_CASH 4.00 EUR, CREDIT CUSTOMER_DEPOSITS a 4.00 EUR",
            "DEBIT COUNTER_CASH 5.00 EUR, CREDIT CUSTOMER_DEPOSITS b 5.00 EUR",
            "DEBIT CUSTOMER_DEPOSITS a 5.00 EUR, CREDIT COUNTER_CASH 5.00 EUR",
            "DEBIT OPENING_BALANCE 5.00 EUR, CREDIT CUSTOMER_DEPOSITS a 5.00 EUR"})
    void depositWithWrongEntriesIsFound(String entries) {
        UUID id = UUID.randomUUID();
        String wrong = withAccountIds(entries);
        schema.execute(deposit(id), posting("DEPOSIT", "deposit_id", id, wrong), balancesFromLedger());

        assertFound(new LedgerDiscrepancy(Type.DEPOSIT, id, FIVE_INTO_A, wrong));
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "DEBIT CUSTOMER_DEPOSITS a 4.00 EUR, CREDIT CUSTOMER_DEPOSITS b 4.00 EUR",
            "DEBIT CUSTOMER_DEPOSITS b 5.00 EUR, CREDIT CUSTOMER_DEPOSITS a 5.00 EUR",
            "DEBIT CUSTOMER_DEPOSITS a 5.00 EUR, CREDIT CUSTOMER_DEPOSITS empty 5.00 EUR",
            "DEBIT COUNTER_CASH 5.00 EUR, CREDIT CUSTOMER_DEPOSITS b 5.00 EUR"})
    void transferWithWrongEntriesIsFound(String entries) {
        UUID id = UUID.randomUUID();
        String wrong = withAccountIds(entries);
        schema.execute(transfer(id), posting("TRANSFER", "transfer_id", id, wrong), balancesFromLedger());

        assertFound(new LedgerDiscrepancy(Type.TRANSFER, id, FIVE_FROM_A_TO_B, wrong));
    }

    private static String withAccountIds(String entries) {
        return entries.replace(" a ", " " + A + " ").replace(" b ", " " + B + " ").replace(" empty ", " " + EMPTY + " ");
    }

    /** A ledger transaction with exactly these entries, written as in {@link LedgerDiscrepancy#actual()}. */
    private static String posting(String type, String idColumn, UUID recordId, String entries) {
        UUID id = UUID.randomUUID();
        StringBuilder sql = new StringBuilder("INSERT INTO ledger_transaction (id, type, " + idColumn
                + ", initiated_by, posted_at, entry_count) VALUES ('" + id + "', '" + type + "', '" + recordId
                + "', gen_random_uuid(), now(), 2)");
        int lineNo = 0;
        for (String entry : entries.split(", ")) {
            String[] parts = entry.split(" ");
            boolean hasAccount = parts.length == 5;
            sql.append("; INSERT INTO ledger_entry (transaction_id, line_no, direction, ledger_account, account_id,"
                    + " amount, currency) VALUES ('" + id + "', " + ++lineNo + ", '" + parts[0] + "', '" + parts[1] + "', "
                    + (hasAccount ? "'" + parts[2] + "'" : "NULL") + ", " + parts[parts.length - 2] + ", '"
                    + parts[parts.length - 1] + "')");
        }
        return sql.toString();
    }

    @Test
    void recordsWithoutLedgerTransactionAreFoundButOlderOnesAreNot() {
        UUID id = UUID.randomUUID();
        UUID otherId = UUID.randomUUID();
        schema.execute(deposit(id), transfer(otherId));

        assertFound(new LedgerDiscrepancy(Type.MISSING_DEPOSIT, id, FIVE_INTO_A, "no ledger transaction"),
                new LedgerDiscrepancy(Type.MISSING_TRANSFER, otherId, FIVE_FROM_A_TO_B, "no ledger transaction"));
    }

    // --- the ledger itself; only possible if somebody disables its triggers ---

    @Test
    void unbalancedLedgerTransactionIsFound() {
        UUID transactionId = transactionOf("deposit_id", depositId);
        withoutTriggers("UPDATE ledger_entry SET amount = 7.00 WHERE line_no = 1 AND transaction_id = '" + transactionId + "'");

        assertFound(
                new LedgerDiscrepancy(Type.DEPOSIT, depositId, FIVE_INTO_A, FIVE_INTO_A.replace("CASH 5.00", "CASH 7.00")),
                new LedgerDiscrepancy(Type.LEDGER_TRANSACTION, transactionId,
                        "2 entries in 1 currency with equal debits and credits",
                        "2 entries in 1 currencies, debits 7.00, credits 5.00"));
    }

    @Test
    void ledgerTransactionWithoutEntriesIsFound() {
        UUID transactionId = transactionOf("transfer_id", transferId);
        withoutTriggers("DELETE FROM ledger_entry WHERE transaction_id = '" + transactionId + "'");

        assertFound(new LedgerDiscrepancy(Type.BALANCE, A, "10.00 EUR", "5.00 EUR"),
                new LedgerDiscrepancy(Type.BALANCE, B, "0.00 EUR", "5.00 EUR"),
                new LedgerDiscrepancy(Type.LEDGER_TRANSACTION, transactionId,
                        "2 entries in 1 currency with equal debits and credits",
                        "0 entries in 0 currencies, debits 0.00, credits 0.00"),
                new LedgerDiscrepancy(Type.TRANSFER, transferId, FIVE_FROM_A_TO_B, "no entries"));
    }

    // --- limit ---

    @Test
    void limitShortensTheListButNotTheTotal() {
        schema.execute(deposit(UUID.randomUUID()), deposit(UUID.randomUUID()), deposit(UUID.randomUUID()));

        ReconciliationReport report = finder.find(2);

        assertThat(report.total()).isEqualTo(3);
        assertThat(report.discrepancies()).hasSize(2).isEqualTo(finder.find(3).discrepancies().subList(0, 2));
        assertThatThrownBy(() -> finder.find(0)).isInstanceOf(IllegalArgumentException.class);
    }

    // --- helpers ---

    private void assertFound(LedgerDiscrepancy... expected) {
        assertThat(finder.find(100)).isEqualTo(new ReconciliationReport(expected.length, List.of(expected)));
    }

    private static String openingBalance(String amount, String currency) {
        UUID id = UUID.randomUUID();
        return "INSERT INTO ledger_transaction (id, type, posted_at, entry_count) VALUES ('" + id
                + "', 'OPENING_BALANCE', now(), 2); INSERT INTO ledger_entry (transaction_id, line_no, ledger_account,"
                + " account_id, direction, amount, currency) VALUES ('" + id + "', 1, 'OPENING_BALANCE', NULL, 'DEBIT', "
                + amount + ", '" + currency + "'), ('" + id + "', 2, 'CUSTOMER_DEPOSITS', '" + A + "', 'CREDIT', "
                + amount + ", '" + currency + "')";
    }

    private static String balancesFromLedger() {
        return "UPDATE account a SET balance_amount = coalesce((SELECT sum(CASE direction WHEN 'CREDIT' THEN amount"
                + " ELSE -amount END) FROM ledger_entry e WHERE e.account_id = a.id), 0)";
    }

    private UUID transactionOf(String column, UUID id) {
        return schema.jdbc.sql("SELECT id FROM ledger_transaction WHERE " + column + " = ?").param(id)
                .query(UUID.class).single();
    }

    private void withoutTriggers(String sql) {
        schema.execute("ALTER TABLE ledger_entry DISABLE TRIGGER USER", sql, "ALTER TABLE ledger_entry ENABLE TRIGGER USER");
    }
}
