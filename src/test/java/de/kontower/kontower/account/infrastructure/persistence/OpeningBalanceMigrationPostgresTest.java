package de.kontower.kontower.account.infrastructure.persistence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.kontower.kontower.support.postgres.PostgresIntegrationTest;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import javax.sql.DataSource;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.FlywayException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.simple.JdbcClient;

/**
 * Migration {@code V9__post_opening_balances.sql} against PostgreSQL in Docker. Every test has its own
 * schema, which is migrated to V8, filled with accounts and then upgraded.
 */
@PostgresIntegrationTest
class OpeningBalanceMigrationPostgresTest {

    private static final long WAIT_SECONDS = 20;
    private static final UUID CUSTOMER = UUID.fromString("00000000-0000-0000-0000-000000000001");
    private static final UUID ACTIVE = UUID.fromString("00000000-0000-0000-0000-000000000011");
    private static final UUID ZERO = UUID.fromString("00000000-0000-0000-0000-000000000012");
    private static final UUID FROZEN = UUID.fromString("00000000-0000-0000-0000-000000000013");
    private static final UUID CLOSED = UUID.fromString("00000000-0000-0000-0000-000000000014");
    private static final UUID DOLLARS = UUID.fromString("00000000-0000-0000-0000-000000000015");

    private final String schema = "opening_" + UUID.randomUUID().toString().replace("-", "");

    @Autowired
    private DataSource dataSource;

    @Autowired
    private JdbcClient jdbc;

    private Flyway flyway;

    @BeforeEach
    void createAccountsAtV8() {
        Flyway.configure().dataSource(dataSource).schemas(schema).target("8").load().migrate();
        flyway = Flyway.configure().dataSource(dataSource).schemas(schema).target("9").load();
        execute("INSERT INTO customer (id, customer_number, first_name, last_name, date_of_birth, status, version)"
                + " VALUES ('" + CUSTOMER + "', '0000000001', 'Ada', 'Lovelace', DATE '1990-05-17', 'ACTIVE', 0)");
        insertAccount(ACTIVE, "DE77100200309970000001", "125.50", "EUR", "ACTIVE", 7);
        insertAccount(ZERO, "DE77100200309970000002", "0.00", "EUR", "ACTIVE", 2);
        insertAccount(FROZEN, "DE77100200309970000003", "0.01", "EUR", "FROZEN", 3);
        insertAccount(CLOSED, "DE77100200309970000004", "0.00", "EUR", "CLOSED", 4);
        insertAccount(DOLLARS, "DE77100200309970000005", "99999999999999999.99", "USD", "ACTIVE", 0);
    }

    @AfterEach
    void dropSchema() {
        jdbc.sql("DROP SCHEMA IF EXISTS " + schema + " CASCADE").update();
    }

    private void insertAccount(UUID id, String iban, String balance, String currency, String status, int version) {
        execute("INSERT INTO account (id, customer_id, iban, balance_amount, balance_currency, status, version) VALUES ('"
                + id + "', '" + CUSTOMER + "', '" + iban + "', " + balance + ", '" + currency + "', '" + status + "', "
                + version + ")");
    }

    // --- content ---

    @Test
    void everyAccountWithMoneyGetsOneBalancedOpeningBalance() {
        Instant before = databaseTime();
        flyway.migrate();
        Instant after = databaseTime();

        assertThat(version()).isEqualTo("9");
        assertThat(strings("""
                SELECT t.type || ' ' || t.entry_count || ' ' || e.line_no || ' ' || e.ledger_account || ' ' || e.direction
                       || ' ' || e.amount || ' ' || e.currency || ' ' || coalesce(e.account_id::text, '-')
                FROM ledger_transaction t JOIN ledger_entry e ON e.transaction_id = t.id
                ORDER BY (SELECT max(account_id::text) FROM ledger_entry WHERE transaction_id = t.id), e.line_no"""))
                .containsExactly(
                        "OPENING_BALANCE 2 1 OPENING_BALANCE DEBIT 125.50 EUR -",
                        "OPENING_BALANCE 2 2 CUSTOMER_DEPOSITS CREDIT 125.50 EUR " + ACTIVE,
                        "OPENING_BALANCE 2 1 OPENING_BALANCE DEBIT 0.01 EUR -",
                        "OPENING_BALANCE 2 2 CUSTOMER_DEPOSITS CREDIT 0.01 EUR " + FROZEN,
                        "OPENING_BALANCE 2 1 OPENING_BALANCE DEBIT 99999999999999999.99 USD -",
                        "OPENING_BALANCE 2 2 CUSTOMER_DEPOSITS CREDIT 99999999999999999.99 USD " + DOLLARS);
        assertThat(count("ledger_transaction WHERE initiated_by IS NOT NULL OR transfer_id IS NOT NULL"
                + " OR deposit_id IS NOT NULL")).isZero();
        List<Instant> postedAt = inSchema("SELECT DISTINCT posted_at FROM ledger_transaction",
                rs -> rs.getTimestamp(1).toInstant());
        assertThat(postedAt).hasSize(1);
        assertThat(postedAt.getFirst()).isBetween(before, after);
        assertLedgerExplainsEveryBalance();
    }

    /** The id must stay the same in every database; the value was calculated outside of PostgreSQL. */
    @Test
    void idIsCalculatedFromTheAccountId() {
        flyway.migrate();

        assertThat(strings("SELECT transaction_id::text FROM ledger_entry WHERE account_id = '" + ACTIVE + "'"))
                .containsExactly("9055ea9f-fc87-90b8-f592-187ab4c985f7");
    }

    @Test
    void accountsAreNotChanged() {
        String accounts = "SELECT a::text FROM account a ORDER BY id";
        List<String> before = strings(accounts);

        flyway.migrate();

        assertThat(strings(accounts)).hasSize(5).isEqualTo(before);
    }

    /** Their amounts are already part of the balances, so posting them would count the money twice. */
    @Test
    void olderDepositsAndTransfersStayUnchangedAndAreNotPosted() {
        execute("INSERT INTO deposit (id, account_id, amount, currency, balance_after, executed_at, idempotency_key)"
                + " VALUES (gen_random_uuid(), '" + ACTIVE + "', 125.51, 'EUR', 125.51, now(), gen_random_uuid())");
        execute("INSERT INTO transfer (id, source_account_id, source_iban, target_account_id, target_iban, amount,"
                + " currency, executed_at, idempotency_key) VALUES (gen_random_uuid(), '" + ACTIVE
                + "', 'DE77100200309970000001', '" + FROZEN + "', 'DE77100200309970000003', 0.01, 'EUR', now(),"
                + " gen_random_uuid())");
        String records = "SELECT d::text FROM deposit d UNION ALL SELECT t::text FROM transfer t";
        List<String> before = strings(records);

        flyway.migrate();

        assertThat(strings(records)).hasSize(2).isEqualTo(before);
        assertThat(strings("SELECT DISTINCT type FROM ledger_transaction")).containsExactly("OPENING_BALANCE");
        assertLedgerExplainsEveryBalance();
    }

    @Test
    void databaseWithoutMoneyGetsNoLedgerRows() {
        execute("UPDATE account SET balance_amount = 0");

        flyway.migrate();

        assertThat(version()).isEqualTo("9");
        assertThat(count("ledger_transaction")).isZero();
        assertThat(count("ledger_entry")).isZero();
    }

    // --- only once, and only into an empty ledger ---

    @Test
    void stopsAtALedgerThatIsNotEmptyAndChangesNothing() {
        execute(ledgerRows(UUID.randomUUID()));

        assertThatThrownBy(flyway::migrate).isInstanceOf(FlywayException.class)
                .hasMessageContaining("opening balances can only be posted to an empty ledger");

        assertThat(version()).isEqualTo("8");
        assertThat(count("ledger_transaction")).isEqualTo(1);
        assertThat(count("ledger_entry")).isEqualTo(2);
    }

    /** Flyway does not run it again, and running the file by hand fails. */
    @Test
    void cannotRunTwice() throws Exception {
        flyway.migrate();
        String ledger = "SELECT t::text FROM ledger_transaction t UNION ALL SELECT e::text FROM ledger_entry e ORDER BY 1";
        List<String> before = strings(ledger);

        assertThat(flyway.migrate().migrationsExecuted).isZero();
        String migration = new ClassPathResource("db/migration/V9__post_opening_balances.sql")
                .getContentAsString(StandardCharsets.UTF_8);
        assertThatThrownBy(() -> execute(migration)).hasStackTraceContaining("empty ledger");

        assertThat(strings(ledger)).hasSize(9).isEqualTo(before);
    }

    // --- running at the same time as the application ---

    @Test
    void waitsForAnOpenTransactionAndTakesOverItsBalance() throws Exception {
        try (Connection open = connection()) {
            execute(open, "UPDATE account SET balance_amount = 175.50, version = version + 1 WHERE id = '" + ACTIVE + "'");
            CompletableFuture<Void> migration = migrateInNewThread();
            awaitMigrationWaitingFor("account");

            open.commit();
            migration.get(WAIT_SECONDS, TimeUnit.SECONDS);
        }

        assertThat(strings("SELECT amount::text FROM ledger_entry WHERE account_id = '" + ACTIVE + "'"))
                .containsExactly("175.50");
        assertLedgerExplainsEveryBalance();
    }

    /**
     * A running use case has changed the account and writes to the ledger while the migration waits. Neither
     * waits for the other forever, and the migration sees the new ledger row and stops.
     */
    @Test
    void runningUseCaseCanStillWriteToTheLedgerWithoutADeadlock() throws Exception {
        try (Connection useCase = connection()) {
            execute(useCase, "UPDATE account SET balance_amount = 135.50, version = version + 1 WHERE id = '" + ACTIVE + "'");
            CompletableFuture<Void> migration = migrateInNewThread();
            awaitMigrationWaitingFor("account");

            execute(useCase, ledgerRows(UUID.randomUUID()));
            useCase.commit();

            assertThatThrownBy(() -> migration.get(WAIT_SECONDS, TimeUnit.SECONDS))
                    .hasStackTraceContaining("empty ledger");
        }

        assertThat(version()).isEqualTo("8");
        assertThat(count("ledger_transaction")).isEqualTo(1);
    }

    /** The migration is stopped after its check, before its last statement. */
    @Test
    void nobodyCanChangeABalanceOrTheLedgerAfterTheCheck() throws Exception {
        CompletableFuture<Void> migration;
        try (Connection blocker = connection()) {
            execute(blocker, "LOCK TABLE ledger_entry IN SHARE MODE");
            migration = migrateInNewThread();
            awaitMigrationWaitingFor("ledger_entry");

            assertHasToWait("UPDATE account SET balance_amount = balance_amount + 1 WHERE id = '" + ACTIVE + "'");
            assertHasToWait("INSERT INTO ledger_transaction (id, type, posted_at, entry_count)"
                    + " VALUES (gen_random_uuid(), 'OPENING_BALANCE', now(), 2)");
            assertThat(count("account")).as("reading is possible").isEqualTo(5);

            blocker.commit();
        }
        migration.get(WAIT_SECONDS, TimeUnit.SECONDS);

        assertThat(version()).isEqualTo("9");
        assertLedgerExplainsEveryBalance();
    }

    private void assertHasToWait(String sql) {
        assertThatThrownBy(() -> execute("SET LOCAL lock_timeout = '200ms'; " + sql))
                .hasStackTraceContaining("lock timeout");
    }

    private CompletableFuture<Void> migrateInNewThread() {
        CompletableFuture<Void> result = new CompletableFuture<>();
        Thread.ofPlatform().daemon().start(() -> {
            try {
                flyway.migrate();
                result.complete(null);
            } catch (Throwable e) {
                result.completeExceptionally(e);
            }
        });
        return result;
    }

    private void awaitMigrationWaitingFor(String table) throws InterruptedException {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(WAIT_SECONDS);
        while (jdbc.sql("SELECT count(*) FROM pg_locks WHERE NOT granted AND relation = CAST(? AS regclass)")
                .param(schema + "." + table).query(Integer.class).single() == 0) {
            assertThat(System.nanoTime()).as("the migration did not wait for " + table).isLessThan(deadline);
            Thread.sleep(10);
        }
    }

    // --- helpers ---

    /** A balanced ledger transaction of 10.00 for the active account. */
    private static String ledgerRows(UUID id) {
        return "INSERT INTO ledger_transaction (id, type, posted_at, entry_count) VALUES ('" + id
                + "', 'OPENING_BALANCE', now(), 2); INSERT INTO ledger_entry (transaction_id, line_no, ledger_account,"
                + " account_id, direction, amount, currency) VALUES ('" + id + "', 1, 'OPENING_BALANCE', NULL, 'DEBIT',"
                + " 10.00, 'EUR'), ('" + id + "', 2, 'CUSTOMER_DEPOSITS', '" + ACTIVE + "', 'CREDIT', 10.00, 'EUR')";
    }

    private void assertLedgerExplainsEveryBalance() {
        assertThat(strings("""
                SELECT a.id::text FROM account a LEFT JOIN ledger_entry e ON e.account_id = a.id
                GROUP BY a.id HAVING a.balance_amount
                    <> coalesce(sum(CASE e.direction WHEN 'CREDIT' THEN e.amount ELSE -e.amount END), 0)"""))
                .as("accounts whose balance differs from the ledger").isEmpty();
        assertThat(inSchema("""
                SELECT coalesce(sum(CASE direction WHEN 'CREDIT' THEN amount ELSE -amount END), 0)
                FROM ledger_entry GROUP BY currency""", rs -> rs.getBigDecimal(1)))
                .as("credits minus debits per currency").isNotEmpty()
                .allSatisfy(difference -> assertThat(difference).isEqualByComparingTo(BigDecimal.ZERO));
    }

    private String version() {
        return flyway.info().current().getVersion().getVersion();
    }

    private Instant databaseTime() {
        return inSchema("SELECT clock_timestamp()", rs -> rs.getTimestamp(1).toInstant()).getFirst();
    }

    private int count(String tableAndCondition) {
        return inSchema("SELECT count(*) FROM " + tableAndCondition, rs -> rs.getInt(1)).getFirst();
    }

    private List<String> strings(String sql) {
        return inSchema(sql, rs -> rs.getString(1));
    }

    private interface RowReader<T> {
        T read(ResultSet rs) throws SQLException;
    }

    private <T> List<T> inSchema(String sql, RowReader<T> reader) {
        try (Connection connection = connection(); Statement statement = connection.createStatement();
                ResultSet rs = statement.executeQuery(sql)) {
            List<T> rows = new ArrayList<>();
            while (rs.next()) {
                rows.add(reader.read(rs));
            }
            connection.rollback();
            return rows;
        } catch (SQLException e) {
            throw new IllegalStateException(e);
        }
    }

    /** Runs the statements in one transaction. */
    private void execute(String sql) {
        try (Connection connection = connection()) {
            execute(connection, sql);
            connection.commit();
        } catch (SQLException e) {
            throw new IllegalStateException(e);
        }
    }

    private static void execute(Connection connection, String sql) throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.execute(sql);
        }
    }

    /** With an open transaction in the schema of this test; the setting ends with the transaction. */
    private Connection connection() throws SQLException {
        Connection connection = dataSource.getConnection();
        connection.setAutoCommit(false);
        execute(connection, "SET LOCAL search_path TO " + schema);
        return connection;
    }
}
