package de.kontower.kontower.account.infrastructure.persistence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.kontower.kontower.support.postgres.PostgresIntegrationTest;
import java.util.List;
import java.util.UUID;
import java.util.function.BiConsumer;
import javax.sql.DataSource;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.FlywayException;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.testcontainers.postgresql.PostgreSQLContainer;

/**
 * Runs the real Flyway migrations from {@code db/migration} against PostgreSQL in Docker and
 * checks the resulting schema. Requires a running Docker daemon.
 */
@PostgresIntegrationTest
class FlywayPostgresMigrationTest {

    @Autowired
    private PostgreSQLContainer postgres;

    @Autowired
    private DataSource dataSource;

    @Autowired
    private JdbcClient jdbc;

    @Test
    void dataSourceUsesTheDynamicallyAssignedContainerUrl() throws Exception {
        assertThat(postgres.isRunning()).isTrue();
        try (var connection = dataSource.getConnection()) {
            assertThat(connection.getMetaData().getURL()).isEqualTo(postgres.getJdbcUrl());
            assertThat(connection.getMetaData().getDatabaseProductName()).isEqualTo("PostgreSQL");
        }
    }

    @Test
    void flywayAppliedAllMigrationsSuccessfully() {
        List<String> versions = jdbc.sql("""
                        SELECT version FROM flyway_schema_history
                        WHERE success AND version IS NOT NULL
                        ORDER BY installed_rank""")
                .query(String.class)
                .list();

        assertThat(versions).containsExactly("1", "2", "3", "4", "5", "6", "7", "8", "9", "10");
    }

    @Test
    void accountTableExistsWithExpectedColumns() {
        List<String> columns = jdbc.sql("""
                        SELECT column_name FROM information_schema.columns
                        WHERE table_schema = current_schema() AND table_name = 'account'
                        ORDER BY ordinal_position""")
                .query(String.class)
                .list();

        assertThat(columns).containsExactly(
                "id", "customer_id", "iban", "balance_amount", "balance_currency", "status", "version");
    }

    @Test
    void transferTableExistsWithExpectedColumns() {
        List<String> columns = jdbc.sql("""
                        SELECT column_name || ' ' || data_type FROM information_schema.columns
                        WHERE table_schema = current_schema() AND table_name = 'transfer'
                        ORDER BY ordinal_position""")
                .query(String.class)
                .list();

        assertThat(columns).containsExactly(
                "id uuid", "source_account_id uuid", "source_iban character varying",
                "target_account_id uuid", "target_iban character varying", "amount numeric",
                "currency character varying", "executed_at timestamp with time zone", "idempotency_key uuid");
    }

    @Test
    void depositTableExistsWithExpectedColumns() {
        List<String> columns = jdbc.sql("""
                        SELECT column_name || ' ' || data_type || ' ' || is_nullable FROM information_schema.columns
                        WHERE table_schema = current_schema() AND table_name = 'deposit'
                        ORDER BY ordinal_position""")
                .query(String.class)
                .list();

        assertThat(columns).containsExactly(
                "id uuid NO", "account_id uuid NO", "amount numeric NO", "currency character varying NO",
                "balance_after numeric NO", "executed_at timestamp with time zone NO", "idempotency_key uuid NO");
    }

    @Test
    void ledgerTablesExistWithExpectedColumns() {
        assertThat(columnsOf("ledger_transaction")).containsExactly(
                "id uuid NO", "type character varying NO", "transfer_id uuid YES", "deposit_id uuid YES",
                "initiated_by uuid YES", "posted_at timestamp with time zone NO", "entry_count integer NO");
        assertThat(columnsOf("ledger_entry")).containsExactly(
                "transaction_id uuid NO", "line_no integer NO", "ledger_account character varying NO",
                "account_id uuid YES", "direction character varying NO", "amount numeric NO",
                "currency character varying NO");
    }

    private List<String> columnsOf(String table) {
        return jdbc.sql("""
                        SELECT column_name || ' ' || data_type || ' ' || is_nullable FROM information_schema.columns
                        WHERE table_schema = current_schema() AND table_name = ?
                        ORDER BY ordinal_position""")
                .param(table)
                .query(String.class)
                .list();
    }

    // --- V5: every account belongs to an existing customer ---

    @Test
    void accountWithoutAnExistingCustomerIsRejected() {
        assertThatThrownBy(() -> insertAccount("account", UUID.randomUUID(), "DE77100200309970000001"))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("fk_account_customer");
    }

    @Test
    void customerWithAnAccountCannotBeDeleted() {
        UUID customerId = insertCustomer("customer", "0000000001");
        insertAccount("account", customerId, "DE77100200309970000001");

        assertThatThrownBy(() -> jdbc.sql("DELETE FROM customer WHERE id = ?").param(customerId).update())
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("fk_account_customer");
    }

    @Test
    void upgradeFromV4KeepsAccountsOfExistingCustomers() {
        inSchemaAtV4((schema, flyway) -> {
            UUID customerId = insertCustomer(schema + ".customer", "0000000001");
            insertAccount(schema + ".account", customerId, "DE77100200309970000001");

            flyway.migrate();

            assertThat(flyway.info().current().getVersion().getVersion()).isEqualTo("10");
            assertThat(customerIdsIn(schema)).containsExactly(customerId);
        });
    }

    @Test
    void upgradeFromV4StopsAtAnAccountWithoutCustomerAndChangesNothing() {
        inSchemaAtV4((schema, flyway) -> {
            UUID missingCustomer = UUID.randomUUID();
            insertAccount(schema + ".account", missingCustomer, "DE77100200309970000001");

            assertThatThrownBy(flyway::migrate)
                    .isInstanceOf(FlywayException.class)
                    .hasMessageContaining("fk_account_customer");

            assertThat(flyway.info().current().getVersion().getVersion()).isEqualTo("4");
            assertThat(customerIdsIn(schema)).containsExactly(missingCustomer);
        });
    }

    /** Runs the test in its own schema, migrated to V4; the Flyway instance migrates it to the latest version. */
    private void inSchemaAtV4(BiConsumer<String, Flyway> test) {
        String schema = "upgrade_" + UUID.randomUUID().toString().replace("-", "");
        try {
            Flyway.configure().dataSource(dataSource).schemas(schema).target("4").load().migrate();
            test.accept(schema, Flyway.configure().dataSource(dataSource).schemas(schema).load());
        } finally {
            jdbc.sql("DROP SCHEMA IF EXISTS " + schema + " CASCADE").update();
        }
    }

    private UUID insertCustomer(String table, String customerNumber) {
        UUID id = UUID.randomUUID();
        jdbc.sql("INSERT INTO " + table + " (id, customer_number, first_name, last_name, date_of_birth, status, version)"
                        + " VALUES (?, ?, 'Ada', 'Lovelace', DATE '1990-05-17', 'ACTIVE', 0)")
                .params(id, customerNumber).update();
        return id;
    }

    private void insertAccount(String table, UUID customerId, String iban) {
        jdbc.sql("INSERT INTO " + table + " (id, customer_id, iban, balance_amount, balance_currency, status, version)"
                        + " VALUES (gen_random_uuid(), ?, ?, 0, 'EUR', 'ACTIVE', 0)")
                .params(customerId, iban).update();
    }

    private List<UUID> customerIdsIn(String schema) {
        return jdbc.sql("SELECT customer_id FROM " + schema + ".account").query(UUID.class).list();
    }

    @Test
    void accountNumberSequenceExistsWithConfiguredRange() {
        var sequence = jdbc.sql("""
                        SELECT start_value, minimum_value, maximum_value, increment, cycle_option
                        FROM information_schema.sequences
                        WHERE sequence_schema = current_schema()
                          AND sequence_name = 'account_number_serial_seq'""")
                .query((rs, row) -> List.of(
                        rs.getString("start_value"), rs.getString("minimum_value"),
                        rs.getString("maximum_value"), rs.getString("increment"),
                        rs.getString("cycle_option")))
                .single();

        assertThat(sequence).containsExactly("1", "1", "9999999", "1", "NO");
    }
}
