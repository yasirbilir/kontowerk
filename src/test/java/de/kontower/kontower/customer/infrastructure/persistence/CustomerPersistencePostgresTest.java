package de.kontower.kontower.customer.infrastructure.persistence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.kontower.kontower.customer.application.CreateCustomerService;
import de.kontower.kontower.customer.application.CustomerNumberGenerator;
import de.kontower.kontower.customer.application.CustomerRepository;
import de.kontower.kontower.customer.domain.Customer;
import de.kontower.kontower.customer.domain.CustomerNumber;
import de.kontower.kontower.customer.domain.CustomerStatus;
import de.kontower.kontower.shared.application.ConcurrencyConflictException;
import de.kontower.kontower.shared.application.TransactionRunner;
import de.kontower.kontower.support.postgres.PostgresIntegrationTest;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationContext;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.simple.JdbcClient;

/**
 * Repository, sequence, table and wiring of the customer module against PostgreSQL in Docker. The
 * database is shared with other tests, so no specific customer numbers are expected.
 */
@PostgresIntegrationTest
class CustomerPersistencePostgresTest {

    private static final LocalDate BORN = LocalDate.of(1990, 5, 17);

    @Autowired
    private ApplicationContext context;

    @Autowired
    private CustomerRepository repository;

    @Autowired
    private CustomerNumberGenerator generator;

    @Autowired
    private CreateCustomerService createCustomerService;

    @Autowired
    private TransactionRunner transactionRunner;

    @Autowired
    private JdbcClient jdbc;

    private Customer newCustomer() {
        return Customer.restore(UUID.randomUUID(), generator.next(), "Ada", "Müller-李", BORN, CustomerStatus.ACTIVE);
    }

    @Test
    void postgresProfileUsesTheDatabaseAdapters() {
        assertThat(context.getBeansOfType(CustomerRepository.class).values())
                .singleElement().isInstanceOf(JpaCustomerRepositoryAdapter.class);
        assertThat(context.getBeansOfType(CustomerNumberGenerator.class).values())
                .singleElement().isInstanceOf(JdbcCustomerNumberGenerator.class);
    }

    // --- repository ---

    @Test
    void savedCustomerCanBeReadBack() {
        Customer customer = newCustomer();

        repository.save(customer);
        Customer loaded = repository.findById(customer.id()).orElseThrow();

        assertThat(loaded).isNotSameAs(customer).isEqualTo(customer);
        assertThat(loaded.customerNumber()).isEqualTo(customer.customerNumber());
        assertThat(loaded.firstName()).isEqualTo("Ada");
        assertThat(loaded.lastName()).isEqualTo("Müller-李");
        assertThat(loaded.dateOfBirth()).isEqualTo(BORN);
        assertThat(loaded.status()).isEqualTo(CustomerStatus.ACTIVE);
        assertThat(repository.findById(UUID.randomUUID())).isEmpty();
    }

    @Test
    void changedStatusIsStoredAndIncrementsTheVersion() {
        Customer customer = newCustomer();
        repository.save(customer);
        assertThat(versionOf(customer.id())).isZero();

        customer.block();
        repository.save(customer);

        assertThat(repository.findById(customer.id()).orElseThrow().status()).isEqualTo(CustomerStatus.BLOCKED);
        assertThat(versionOf(customer.id())).isEqualTo(1);
    }

    @Test
    void rejectsANumberOfAnotherCustomer() {
        Customer first = newCustomer();
        repository.save(first);
        Customer second = Customer.restore(UUID.randomUUID(), first.customerNumber(), "Grace", "Hopper", BORN,
                CustomerStatus.ACTIVE);

        assertThatThrownBy(() -> repository.save(second))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("already assigned");

        assertThat(repository.findById(second.id())).isEmpty();
    }

    @Test
    void rejectsADifferentNumberForAStoredCustomer() {
        Customer customer = newCustomer();
        repository.save(customer);
        Customer changed = Customer.restore(customer.id(), generator.next(), "Ada", "Lovelace", BORN,
                CustomerStatus.ACTIVE);

        assertThatThrownBy(() -> repository.save(changed)).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void concurrentChangeIsReportedAsAConflict() {
        Customer customer = newCustomer();
        repository.save(customer);

        assertThatThrownBy(() -> transactionRunner.inTransaction(() -> {
            Customer read = repository.findById(customer.id()).orElseThrow();
            CompletableFuture.runAsync(() -> {
                customer.block();
                repository.save(customer);
            }).join();
            read.block();
            repository.save(read);
            return null;
        })).isInstanceOf(ConcurrencyConflictException.class);
    }

    // --- transaction ---

    @Test
    void createdCustomerIsRolledBackButItsNumberIsNotReused() {
        AtomicReference<Customer> created = new AtomicReference<>();

        assertThatThrownBy(() -> transactionRunner.inTransaction(() -> {
            created.set(createCustomerService.createCustomer("Ada", "Lovelace", BORN));
            throw new IllegalStateException("later step failed");
        })).hasMessage("later step failed");

        assertThat(repository.findById(created.get().id())).isEmpty();
        assertThat(Long.parseLong(generator.next().value()))
                .isGreaterThan(Long.parseLong(created.get().customerNumber().value()));
    }

    // --- sequence ---

    @Test
    void concurrentCallersNeverGetTheSameNumber() throws Exception {
        int threads = 8;
        int callsPerThread = 50;
        Set<CustomerNumber> distinct = ConcurrentHashMap.newKeySet();

        try (ExecutorService pool = Executors.newFixedThreadPool(threads)) {
            List<Future<?>> results = new ArrayList<>();
            for (int t = 0; t < threads; t++) {
                results.add(pool.submit(() -> {
                    for (int i = 0; i < callsPerThread; i++) {
                        distinct.add(generator.next());
                    }
                }));
            }
            for (Future<?> result : results) {
                result.get();
            }
        }

        assertThat(distinct).hasSize(threads * callsPerThread);
    }

    @Test
    void sequenceContainsOnlyTenDigitNumbersAndDoesNotCycle() {
        List<String> sequence = jdbc.sql("""
                        SELECT start_value, minimum_value, maximum_value, increment, cycle_option
                        FROM information_schema.sequences
                        WHERE sequence_schema = current_schema() AND sequence_name = 'customer_number_seq'""")
                .query((rs, row) -> List.of(rs.getString(1), rs.getString(2), rs.getString(3), rs.getString(4),
                        rs.getString(5)))
                .single();

        assertThat(sequence).containsExactly("1000000000", "1000000000", "9999999999", "1", "NO");
    }

    // --- table ---

    @Test
    void tableHasTheExpectedColumns() {
        List<String> columns = jdbc.sql("""
                        SELECT column_name || ' ' || data_type || ' ' || is_nullable
                        FROM information_schema.columns
                        WHERE table_schema = current_schema() AND table_name = 'customer'
                        ORDER BY ordinal_position""")
                .query(String.class)
                .list();

        assertThat(columns).containsExactly("id uuid NO", "customer_number character varying NO",
                "first_name character varying NO", "last_name character varying NO", "date_of_birth date NO",
                "status character varying NO", "version bigint NO");
    }

    /** Direct SQL cannot break the domain rules either. */
    @ParameterizedTest
    @CsvSource({
            "123,        Ada,  Lovelace, 1990-05-17, ACTIVE,  ck_customer_number_format",
            "12345678x0, Ada,  Lovelace, 1990-05-17, ACTIVE,  ck_customer_number_format",
            "0000000001, '  ', Lovelace, 1990-05-17, ACTIVE,  ck_customer_first_name",
            "0000000001, Ada,  '',       1990-05-17, ACTIVE,  ck_customer_last_name",
            "0000000001, Ada,  Lovelace, 1899-12-31, ACTIVE,  ck_customer_date_of_birth",
            "0000000001, Ada,  Lovelace, 1990-05-17, UNKNOWN, ck_customer_status"})
    void checkConstraintsRejectInvalidRows(String number, String firstName, String lastName, LocalDate dateOfBirth,
            String status, String constraint) {
        assertThatThrownBy(() -> jdbc.sql("""
                        INSERT INTO customer
                            (id, customer_number, first_name, last_name, date_of_birth, status, version)
                        VALUES (?, ?, ?, ?, ?, ?, 0)""")
                .params(UUID.randomUUID(), number, firstName, lastName, dateOfBirth, status)
                .update())
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining(constraint);
    }

    private long versionOf(UUID id) {
        return jdbc.sql("SELECT version FROM customer WHERE id = ?").param(id).query(Long.class).single();
    }
}
