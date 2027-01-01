package de.kontower.kontower.customer.infrastructure.persistence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.kontower.kontower.customer.domain.Customer;
import de.kontower.kontower.customer.domain.CustomerNumber;
import de.kontower.kontower.customer.domain.CustomerStatus;
import java.time.LocalDate;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class InMemoryCustomerRepositoryTest {

    private final InMemoryCustomerRepository repository = new InMemoryCustomerRepository();

    private static Customer customer(UUID id, String number) {
        return Customer.restore(id, CustomerNumber.of(number), "Ada", "Lovelace", LocalDate.of(1990, 5, 17),
                CustomerStatus.ACTIVE);
    }

    @Test
    void findsOnlyStoredCustomers() {
        Customer customer = customer(UUID.randomUUID(), "1000000000");
        repository.save(customer);

        assertThat(repository.findById(customer.id())).contains(customer);
        assertThat(repository.findById(UUID.randomUUID())).isEmpty();
    }

    @Test
    void onlySaveChangesTheStoredState() {
        Customer customer = customer(UUID.randomUUID(), "1000000000");
        repository.save(customer);

        customer.block();
        repository.findById(customer.id()).orElseThrow().block();
        assertThat(repository.findById(customer.id()).orElseThrow().status()).isEqualTo(CustomerStatus.ACTIVE);

        repository.save(customer);
        assertThat(repository.findById(customer.id()).orElseThrow().status()).isEqualTo(CustomerStatus.BLOCKED);
    }

    @Test
    void rejectsANumberOfAnotherCustomer() {
        repository.save(customer(UUID.randomUUID(), "1000000000"));
        Customer second = customer(UUID.randomUUID(), "1000000000");

        assertThatThrownBy(() -> repository.save(second)).isInstanceOf(IllegalStateException.class);

        assertThat(repository.findById(second.id())).isEmpty();
    }

    @Test
    void rejectsADifferentNumberForAStoredCustomer() {
        UUID id = UUID.randomUUID();
        repository.save(customer(id, "1000000000"));

        assertThatThrownBy(() -> repository.save(customer(id, "1000000001")))
                .isInstanceOf(IllegalStateException.class);

        assertThat(repository.findById(id).orElseThrow().customerNumber().value()).isEqualTo("1000000000");
    }

    @Test
    void snapshotRestoresCustomersStatusAndNumbers() {
        Customer existing = customer(UUID.randomUUID(), "1000000000");
        repository.save(existing);
        Runnable restore = repository.snapshot();

        existing.block();
        repository.save(existing);
        Customer added = customer(UUID.randomUUID(), "1000000001");
        repository.save(added);
        restore.run();

        assertThat(repository.findById(existing.id()).orElseThrow().status()).isEqualTo(CustomerStatus.ACTIVE);
        assertThat(repository.findById(added.id())).isEmpty();
        repository.save(customer(UUID.randomUUID(), "1000000001")); // the number is free again
    }
}
