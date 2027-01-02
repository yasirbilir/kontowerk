package de.kontower.kontower.account.infrastructure.persistence;

import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.UUID;
import org.flywaydb.core.Flyway;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.postgresql.PostgreSQLContainer;

/**
 * A schema of its own for one test, with the active accounts {@link #A} and {@link #B} without money. It starts
 * at V8: the ledger exists, but nothing is posted yet. The SQL made here always moves 5.00 EUR.
 */
final class LedgerTestSchema {

    static final UUID A = UUID.fromString("00000000-0000-0000-0000-000000000011");
    static final UUID B = UUID.fromString("00000000-0000-0000-0000-000000000012");
    private static final UUID CUSTOMER = UUID.fromString("00000000-0000-0000-0000-000000000001");

    final String name = "ledger_" + UUID.randomUUID().toString().replace("-", "");
    /** Every connection works in this schema. */
    final DriverManagerDataSource dataSource;
    final JdbcClient jdbc;

    LedgerTestSchema(PostgreSQLContainer postgres) {
        String url = postgres.getJdbcUrl();
        dataSource = new DriverManagerDataSource(url + (url.contains("?") ? "&" : "?") + "currentSchema=" + name,
                postgres.getUsername(), postgres.getPassword());
        jdbc = JdbcClient.create(dataSource);
        migrateTo("8");
        jdbc.sql("INSERT INTO customer (id, customer_number, first_name, last_name, date_of_birth, status, version)"
                + " VALUES (?, '0000000001', 'Ada', 'Lovelace', DATE '1990-05-17', 'ACTIVE', 0)").param(CUSTOMER).update();
        insertAccount(A, "DE77100200309970000001");
        insertAccount(B, "DE77100200309970000002");
    }

    void insertAccount(UUID id, String iban) {
        jdbc.sql("INSERT INTO account (id, customer_id, iban, balance_amount, balance_currency, status, version)"
                + " VALUES (?, ?, ?, 0, 'EUR', 'ACTIVE', 0)").params(id, CUSTOMER, iban).update();
    }

    void drop() {
        jdbc.sql("DROP SCHEMA IF EXISTS " + name + " CASCADE").update();
    }

    void migrateTo(String version) {
        Flyway.configure().dataSource(dataSource).schemas(name).target(version).load().migrate();
    }

    /** A deposit into {@link #A}. */
    static String deposit(UUID id) {
        return "INSERT INTO deposit (id, account_id, amount, currency, balance_after, executed_at, idempotency_key)"
                + " VALUES ('" + id + "', '" + A + "', 5.00, 'EUR', 5.00, clock_timestamp(), gen_random_uuid())";
    }

    /** A transfer from {@link #A} to {@link #B}. */
    static String transfer(UUID id) {
        return "INSERT INTO transfer (id, source_account_id, source_iban, target_account_id, target_iban, amount,"
                + " currency, executed_at, idempotency_key) VALUES ('" + id + "', '" + A + "', 'DE77100200309970000001', '"
                + B + "', 'DE77100200309970000002', 5.00, 'EUR', clock_timestamp(), gen_random_uuid())";
    }

    /** The ledger transaction of {@link #deposit}. */
    static String depositPosting(UUID depositId) {
        return posting("DEPOSIT", "deposit_id", depositId, "'COUNTER_CASH', NULL", A);
    }

    /** The ledger transaction of {@link #transfer}. */
    static String transferPosting(UUID transferId) {
        return posting("TRANSFER", "transfer_id", transferId, "'CUSTOMER_DEPOSITS', '" + A + "'", B);
    }

    private static String posting(String type, String idColumn, UUID recordId, String debited, UUID credited) {
        UUID id = UUID.randomUUID();
        return "INSERT INTO ledger_transaction (id, type, " + idColumn + ", initiated_by, posted_at, entry_count)"
                + " VALUES ('" + id + "', '" + type + "', '" + recordId + "', gen_random_uuid(), now(), 2);"
                + " INSERT INTO ledger_entry (transaction_id, line_no, ledger_account, account_id, direction, amount, currency)"
                + " VALUES ('" + id + "', 1, " + debited + ", 'DEBIT', 5.00, 'EUR'),"
                + " ('" + id + "', 2, 'CUSTOMER_DEPOSITS', '" + credited + "', 'CREDIT', 5.00, 'EUR')";
    }

    Connection openTransaction() throws SQLException {
        Connection connection = dataSource.getConnection();
        connection.setAutoCommit(false);
        return connection;
    }

    /** Runs the statements in one transaction. */
    void execute(String... statements) {
        try (Connection connection = openTransaction()) {
            for (String sql : statements) {
                execute(connection, sql);
            }
            connection.commit();
        } catch (SQLException e) {
            throw new IllegalStateException(e);
        }
    }

    static void execute(Connection connection, String sql) throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.execute(sql);
        }
    }
}
