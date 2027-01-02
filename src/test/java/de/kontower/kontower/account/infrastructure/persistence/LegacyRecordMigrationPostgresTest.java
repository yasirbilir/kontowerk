package de.kontower.kontower.account.infrastructure.persistence;

import static de.kontower.kontower.account.infrastructure.persistence.LedgerTestSchema.A;
import static de.kontower.kontower.account.infrastructure.persistence.LedgerTestSchema.deposit;
import static de.kontower.kontower.account.infrastructure.persistence.LedgerTestSchema.depositPosting;
import static de.kontower.kontower.account.infrastructure.persistence.LedgerTestSchema.execute;
import static de.kontower.kontower.account.infrastructure.persistence.LedgerTestSchema.transfer;
import static de.kontower.kontower.account.infrastructure.persistence.LedgerTestSchema.transferPosting;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.kontower.kontower.support.postgres.PostgresIntegrationTest;
import java.math.BigDecimal;
import java.sql.Connection;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.testcontainers.postgresql.PostgreSQLContainer;

/**
 * Migration {@code V10__mark_records_before_ledger.sql} against PostgreSQL in Docker. Every test has its
 * own {@link LedgerTestSchema}.
 */
@PostgresIntegrationTest
class LegacyRecordMigrationPostgresTest {

    private static final long WAIT_SECONDS = 20;

    @Autowired
    private PostgreSQLContainer postgres;

    private LedgerTestSchema schema;
    private JdbcClient jdbc;

    @BeforeEach
    void createSchemaAtV8() {
        schema = new LedgerTestSchema(postgres);
        jdbc = schema.jdbc;
    }

    @AfterEach
    void dropSchema() {
        schema.drop();
    }

    // --- content ---

    @Test
    void onlyRecordsWithoutLedgerTransactionAreMarked() {
        UUID oldDeposit = UUID.randomUUID();
        UUID oldTransfer = UUID.randomUUID();
        schema.execute(deposit(oldDeposit), transfer(oldTransfer));
        setBalance(A, "5.00");
        schema.migrateTo("9");
        UUID postedDeposit = UUID.randomUUID();
        UUID postedTransfer = UUID.randomUUID();
        schema.execute(deposit(postedDeposit), depositPosting(postedDeposit),
                transfer(postedTransfer), transferPosting(postedTransfer));
        List<String> before = allOtherRows();

        schema.migrateTo("10");

        assertThat(markedDeposits()).containsExactly(oldDeposit);
        assertThat(markedTransfers()).containsExactly(oldTransfer);
        assertThat(count("ledger_legacy_record")).isEqualTo(2);
        assertThat(allOtherRows()).isEqualTo(before);
    }

    /** V9 then posts no opening balance, so the ledger itself does not show when it started. */
    @Test
    void recordsAreMarkedAlsoIfEveryBalanceWasZero() {
        UUID oldDeposit = UUID.randomUUID();
        UUID oldTransfer = UUID.randomUUID();
        schema.execute(deposit(oldDeposit), transfer(oldTransfer));

        schema.migrateTo("10");

        assertThat(count("ledger_transaction")).isZero();
        assertThat(markedDeposits()).containsExactly(oldDeposit);
        assertThat(markedTransfers()).containsExactly(oldTransfer);
    }

    @Test
    void newDatabaseHasAnEmptyList() {
        schema.migrateTo("10");

        assertThat(count("ledger_legacy_record")).isZero();
    }

    // --- running at the same time as the application ---

    /** A date could not do this: the deposit is later than the start of V9, but part of its opening balance. */
    @Test
    void depositCommittedWhileV9WaitsIsMarked() throws Exception {
        UUID lateDeposit = UUID.randomUUID();
        CompletableFuture<Void> migration;
        try (Connection open = schema.openTransaction()) {
            execute(open, "UPDATE account SET balance_amount = 5.00 WHERE id = '" + A + "'");
            migration = migrateInNewThread("10");
            awaitMigrationWaitingFor("account");
            execute(open, deposit(lateDeposit));
            open.commit();
        }
        migration.get(WAIT_SECONDS, TimeUnit.SECONDS);

        assertThat(jdbc.sql("SELECT amount FROM ledger_entry WHERE account_id = ?").param(A)
                .query(BigDecimal.class).single()).isEqualByComparingTo("5.00");
        assertThat(jdbc.sql("SELECT d.executed_at > t.posted_at FROM deposit d, ledger_transaction t")
                .query(Boolean.class).single()).as("deposit is later than the opening balance").isTrue();
        assertThat(markedDeposits()).containsExactly(lateDeposit);
    }

    /** The migration waits for the record and then also sees its ledger transaction. */
    @ParameterizedTest
    @ValueSource(strings = {"deposit", "transfer"})
    void recordThatIsJustBeingPostedIsNotMarked(String table) throws Exception {
        schema.migrateTo("9");
        UUID id = UUID.randomUUID();
        CompletableFuture<Void> migration;
        try (Connection useCase = schema.openTransaction()) {
            execute(useCase, table.equals("deposit") ? deposit(id) : transfer(id));
            migration = migrateInNewThread("10");
            awaitMigrationWaitingFor(table);
            execute(useCase, table.equals("deposit") ? depositPosting(id) : transferPosting(id));
            useCase.commit();
        }
        migration.get(WAIT_SECONDS, TimeUnit.SECONDS);

        assertThat(count("ledger_transaction")).isEqualTo(1);
        assertThat(count("ledger_legacy_record")).isZero();
    }

    // --- the list is closed ---

    @ParameterizedTest
    @ValueSource(strings = {
            "INSERT INTO ledger_legacy_record (deposit_id) SELECT id FROM deposit",
            "UPDATE ledger_legacy_record SET deposit_id = deposit_id",
            "DELETE FROM ledger_legacy_record",
            "TRUNCATE ledger_legacy_record"})
    void listCannotBeChanged(String sql) {
        UUID oldDeposit = UUID.randomUUID();
        schema.execute(deposit(oldDeposit));
        schema.migrateTo("10");

        assertThatThrownBy(() -> jdbc.sql(sql).update())
                .hasStackTraceContaining("is not allowed: rows of ledger_legacy_record never change");

        assertThat(markedDeposits()).containsExactly(oldDeposit);
    }

    // --- helpers ---

    private void setBalance(UUID account, String balance) {
        jdbc.sql("UPDATE account SET balance_amount = ? WHERE id = ?").params(new BigDecimal(balance), account).update();
    }

    private List<UUID> markedDeposits() {
        return jdbc.sql("SELECT deposit_id FROM ledger_legacy_record WHERE deposit_id IS NOT NULL").query(UUID.class).list();
    }

    private List<UUID> markedTransfers() {
        return jdbc.sql("SELECT transfer_id FROM ledger_legacy_record WHERE transfer_id IS NOT NULL").query(UUID.class).list();
    }

    private int count(String table) {
        return jdbc.sql("SELECT count(*) FROM " + table).query(Integer.class).single();
    }

    private List<String> allOtherRows() {
        return jdbc.sql("""
                SELECT a::text FROM account a UNION ALL SELECT d::text FROM deposit d
                UNION ALL SELECT r::text FROM transfer r UNION ALL SELECT t::text FROM ledger_transaction t
                UNION ALL SELECT e::text FROM ledger_entry e ORDER BY 1""").query(String.class).list();
    }

    private CompletableFuture<Void> migrateInNewThread(String version) {
        CompletableFuture<Void> result = new CompletableFuture<>();
        Thread.ofPlatform().daemon().start(() -> {
            try {
                schema.migrateTo(version);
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
                .param(schema.name + "." + table).query(Integer.class).single() == 0) {
            assertThat(System.nanoTime()).as("the migration did not wait for " + table).isLessThan(deadline);
            Thread.sleep(10);
        }
    }
}
