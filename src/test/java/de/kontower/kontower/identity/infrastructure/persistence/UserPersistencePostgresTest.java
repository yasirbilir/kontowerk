package de.kontower.kontower.identity.infrastructure.persistence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.kontower.kontower.identity.domain.User;
import de.kontower.kontower.shared.application.ConcurrencyConflictException;
import de.kontower.kontower.support.postgres.PostgresIntegrationTest;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import javax.sql.DataSource;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.simple.JdbcClient;

/** The repository contract, the table {@code app_user} and migration V6 against PostgreSQL in Docker. */
@PostgresIntegrationTest
class UserPersistencePostgresTest extends UserRepositoryContract {

    private static final String VALID_HASH = "{bcrypt}x";

    @Autowired
    private JdbcClient jdbc;

    @Autowired
    private DataSource dataSource;

    @Test
    void postgresProfileUsesTheDatabaseRepository() {
        assertThat(repository).isInstanceOf(JpaUserRepositoryAdapter.class);
    }

    @Test
    void userOfAnUnknownCustomerIsRejected() {
        User user = User.registerCustomer(UUID.randomUUID(), newEmail(), HASH, UUID.randomUUID());

        assertThatThrownBy(() -> repository.save(user))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("fk_app_user_customer");
    }

    @Test
    void concurrentChangeIsReportedAsAConflict() {
        User user = newUser();
        repository.save(user);

        assertThatThrownBy(() -> transactionRunner.inTransaction(() -> {
            User read = repository.findByEmail(user.email()).orElseThrow();
            CompletableFuture.runAsync(() -> {
                user.lock();
                repository.save(user);
            }).join();
            read.lock();
            repository.save(read);
            return null;
        })).isInstanceOf(ConcurrencyConflictException.class);
    }

    /**
     * The overlap of two starting applications that no start can be timed for. All employees are hidden in
     * the first transaction, which is rolled back at the end.
     */
    @Test
    void secondFirstEmployeeWaitsUntilTheFirstTransactionEnds() {
        AtomicReference<CompletableFuture<Boolean>> second = new AtomicReference<>();
        repository.save(newEmployee());

        assertThatThrownBy(() -> transactionRunner.inTransaction(() -> {
            jdbc.sql("DELETE FROM app_user WHERE role = 'EMPLOYEE'").update();
            assertThat(repository.saveFirstEmployee(newEmployee())).isTrue();
            second.set(CompletableFuture.supplyAsync(() ->
                    transactionRunner.inTransaction(() -> repository.saveFirstEmployee(newEmployee()))));
            waitUntilSomebodyWaitsForAnAdvisoryLock();
            throw new IllegalStateException("roll back");
        })).hasMessage("roll back");

        assertThat(second.get().orTimeout(20, TimeUnit.SECONDS).join()).isFalse();
    }

    private void waitUntilSomebodyWaitsForAnAdvisoryLock() {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
        while (jdbc.sql("SELECT count(*) FROM pg_locks WHERE locktype = 'advisory' AND NOT granted")
                .query(Long.class).single() == 0) {
            assertThat(System.nanoTime()).as("nobody waits for the lock").isLessThan(deadline);
        }
    }

    @Test
    void tableHasTheExpectedColumns() {
        List<String> columns = jdbc.sql("""
                        SELECT column_name || ' ' || data_type || ' ' || is_nullable
                        FROM information_schema.columns
                        WHERE table_schema = current_schema() AND table_name = 'app_user'
                        ORDER BY ordinal_position""")
                .query(String.class)
                .list();

        assertThat(columns).containsExactly("id uuid NO", "email character varying NO",
                "password_hash character varying NO", "role character varying NO", "status character varying NO",
                "customer_id uuid YES", "version bigint NO");
    }

    /** Direct SQL cannot break the domain rules either. */
    @ParameterizedTest
    @CsvSource({
            "Ada@example.de,     {bcrypt}x,      EMPLOYEE, ACTIVE,  false, ck_app_user_email_normalized",
            "' ada@example.de',  {bcrypt}x,      EMPLOYEE, ACTIVE,  false, ck_app_user_email_normalized",
            "'',                 {bcrypt}x,      EMPLOYEE, ACTIVE,  false, ck_app_user_email_normalized",
            "ada@example.de,     plain password, EMPLOYEE, ACTIVE,  false, ck_app_user_password_hash",
            "ada@example.de,     {bcrypt},       EMPLOYEE, ACTIVE,  false, ck_app_user_password_hash",
            "ada@example.de,     {bcrypt}x,      EMPLOYEE, UNKNOWN, false, ck_app_user_status",
            "ada@example.de,     {bcrypt}x,      EMPLOYEE, ACTIVE,  true,  ck_app_user_role_customer",
            "ada@example.de,     {bcrypt}x,      CUSTOMER, ACTIVE,  false, ck_app_user_role_customer"})
    void checkConstraintsRejectInvalidRows(String email, String hash, String role, String status,
            boolean withCustomer, String constraint) {
        UUID customerId = withCustomer ? newCustomer() : null;

        assertThatThrownBy(() -> insertUser("app_user", email, hash, role, status, customerId))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining(constraint);
    }

    /** An unknown role breaks two constraints; PostgreSQL decides which one it names. */
    @Test
    void unknownRoleIsRejected() {
        assertThatThrownBy(() -> insertUser("app_user", "ada@example.de", VALID_HASH, "ADMIN", "ACTIVE", null))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("ck_app_user_role");
    }

    @Test
    void upgradeFromV5KeepsCustomersAndAllowsUsersForThem() {
        String schema = "upgrade_" + UUID.randomUUID().toString().replace("-", "");
        try {
            Flyway.configure().dataSource(dataSource).schemas(schema).target("5").load().migrate();
            UUID customerId = UUID.randomUUID();
            jdbc.sql("INSERT INTO " + schema + ".customer (id, customer_number, first_name, last_name, date_of_birth,"
                            + " status, version) VALUES (?, '0000000001', 'Ada', 'L', DATE '1990-05-17', 'ACTIVE', 0)")
                    .param(customerId).update();

            Flyway.configure().dataSource(dataSource).schemas(schema).target("6").load().migrate();
            insertUser(schema + ".app_user", "ada@example.de", VALID_HASH, "CUSTOMER", "ACTIVE", customerId);

            assertThat(jdbc.sql("SELECT customer_id FROM " + schema + ".app_user").query(UUID.class).list())
                    .containsExactly(customerId);
        } finally {
            jdbc.sql("DROP SCHEMA IF EXISTS " + schema + " CASCADE").update();
        }
    }

    private void insertUser(String table, String email, String hash, String role, String status, UUID customerId) {
        jdbc.sql("INSERT INTO " + table + " (id, email, password_hash, role, status, customer_id, version)"
                        + " VALUES (gen_random_uuid(), :email, :hash, :role, :status, CAST(:customer AS UUID), 0)")
                .param("email", email).param("hash", hash).param("role", role).param("status", status)
                .param("customer", customerId == null ? null : customerId.toString())
                .update();
    }
}
