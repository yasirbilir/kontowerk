package de.kontower.kontower.customer.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.kontower.kontower.customer.domain.Customer;
import de.kontower.kontower.customer.domain.CustomerNumber;
import de.kontower.kontower.customer.domain.CustomerStatus;
import de.kontower.kontower.customer.domain.InvalidCustomerDataException;
import de.kontower.kontower.customer.infrastructure.persistence.InMemoryCustomerNumberGenerator;
import de.kontower.kontower.customer.infrastructure.persistence.InMemoryCustomerRepository;
import de.kontower.kontower.shared.application.TransactionRunner;
import de.kontower.kontower.shared.persistence.DirectTransactionRunner;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;
import org.junit.jupiter.api.Test;

/** {@link CreateCustomerService} with the in-memory adapters and a fixed clock. */
class CreateCustomerServiceTest {

    private static final LocalDate BORN = LocalDate.of(1990, 5, 17);
    /** 23:30 on 31 December in UTC, but already 1 January in Berlin. */
    private static final Instant NOW = Instant.parse("2026-12-31T23:30:00Z");

    private final InMemoryCustomerRepository repository = new InMemoryCustomerRepository();
    private final TransactionRunner runner = new DirectTransactionRunner(repository);

    private CreateCustomerService service(CustomerRepository repository, CustomerNumberGenerator generator) {
        return new CreateCustomerService(repository, generator, runner, Clock.fixed(NOW, ZoneOffset.UTC));
    }

    @Test
    void createsAndStoresAnActiveCustomer() {
        Customer created = service(repository, () -> CustomerNumber.of("1234567890"))
                .createCustomer("Ada", "Lovelace", BORN);

        Customer stored = repository.findById(created.id()).orElseThrow();
        assertThat(stored.customerNumber()).isEqualTo(CustomerNumber.of("1234567890"));
        assertThat(stored.firstName()).isEqualTo("Ada");
        assertThat(stored.lastName()).isEqualTo("Lovelace");
        assertThat(stored.dateOfBirth()).isEqualTo(BORN);
        assertThat(stored.status()).isEqualTo(CustomerStatus.ACTIVE);
    }

    @Test
    void customersWithTheSameDataGetDifferentIdsAndNumbers() {
        CreateCustomerService service = service(repository, new InMemoryCustomerNumberGenerator());

        Customer first = service.createCustomer("Ada", "Lovelace", BORN);
        Customer second = service.createCustomer("Ada", "Lovelace", BORN);

        assertThat(first.id()).isNotEqualTo(second.id());
        assertThat(first.customerNumber()).isNotEqualTo(second.customerNumber());
    }

    @Test
    void aNumberThatIsAlreadyAssignedIsRejectedAndTheFirstCustomerIsKept() {
        CreateCustomerService service = service(repository, () -> CustomerNumber.of("1234567890"));
        Customer first = service.createCustomer("Ada", "Lovelace", BORN);

        assertThatThrownBy(() -> service.createCustomer("Grace", "Hopper", BORN))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("already assigned");

        assertThat(repository.findById(first.id()).orElseThrow().firstName()).isEqualTo("Ada");
    }

    @Test
    void todayIsTheDateInTheTimeZoneOfTheClock() {
        LocalDate newYear = LocalDate.of(2027, 1, 1);
        CustomerNumberGenerator generator = new InMemoryCustomerNumberGenerator();
        CreateCustomerService berlin = new CreateCustomerService(repository, generator, runner,
                Clock.fixed(NOW, ZoneId.of("Europe/Berlin")));

        assertThat(berlin.createCustomer("Ada", "Lovelace", newYear).dateOfBirth()).isEqualTo(newYear);
        assertThatThrownBy(() -> service(repository, generator).createCustomer("Ada", "Lovelace", newYear))
                .isInstanceOf(InvalidCustomerDataException.class)
                .hasMessage("dateOfBirth must not be in the future");
    }

    @Test
    void numberAllocationAndSaveRunInOneReadWriteTransaction() {
        AtomicReference<String> log = new AtomicReference<>("");
        TransactionRunner recording = new TransactionRunner() {
            @Override
            public <T> T inTransaction(Supplier<T> work) {
                log.updateAndGet(s -> s + "begin ");
                T result = work.get();
                log.updateAndGet(s -> s + "commit");
                return result;
            }

            @Override
            public <T> T inReadOnlyTransaction(Supplier<T> work) {
                throw new AssertionError("must be a read-write transaction");
            }
        };
        CustomerRepository recordingRepository = new CustomerRepository() {
            @Override
            public void save(Customer customer) {
                log.updateAndGet(s -> s + "save ");
            }

            @Override
            public Optional<Customer> findById(UUID id) {
                return Optional.empty();
            }
        };

        new CreateCustomerService(recordingRepository, () -> {
            log.updateAndGet(s -> s + "number ");
            return CustomerNumber.of("1234567890");
        }, recording, Clock.fixed(NOW, ZoneOffset.UTC)).createCustomer("Ada", "Lovelace", BORN);

        assertThat(log).hasValue("begin number save commit");
    }

    /** The customer is already stored when the failure happens, so only a rollback can remove it. */
    @Test
    void failureAfterTheSaveLeavesNoCustomerBehind() {
        AtomicReference<Customer> saved = new AtomicReference<>();
        CustomerRepository failing = new CustomerRepository() {
            @Override
            public void save(Customer customer) {
                repository.save(customer);
                saved.set(customer);
                throw new IllegalStateException("storage failed");
            }

            @Override
            public Optional<Customer> findById(UUID id) {
                return repository.findById(id);
            }
        };
        CustomerNumberGenerator sameNumber = () -> CustomerNumber.of("1234567890");

        assertThatThrownBy(() -> service(failing, sameNumber).createCustomer("Ada", "Lovelace", BORN))
                .hasMessage("storage failed");

        assertThat(repository.findById(saved.get().id())).isEmpty();
        // The number is free again in the repository, too.
        assertThat(service(repository, sameNumber).createCustomer("Ada", "Lovelace", BORN)).isNotNull();
    }

    @Test
    void rejectsMissingArguments() {
        CreateCustomerService service = service(repository, () -> {
            throw new AssertionError("no number may be allocated");
        });

        assertThatThrownBy(() -> service.createCustomer(null, "Lovelace", BORN))
                .isInstanceOf(NullPointerException.class).hasMessageContaining("firstName");
        assertThatThrownBy(() -> service.createCustomer("Ada", null, BORN))
                .isInstanceOf(NullPointerException.class).hasMessageContaining("lastName");
        assertThatThrownBy(() -> service.createCustomer("Ada", "Lovelace", null))
                .isInstanceOf(NullPointerException.class).hasMessageContaining("dateOfBirth");
    }
}
