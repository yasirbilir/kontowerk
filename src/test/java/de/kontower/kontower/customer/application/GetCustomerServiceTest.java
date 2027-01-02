package de.kontower.kontower.customer.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.kontower.kontower.customer.domain.Customer;
import de.kontower.kontower.customer.domain.CustomerNumber;
import de.kontower.kontower.customer.domain.CustomerStatus;
import de.kontower.kontower.customer.infrastructure.persistence.InMemoryCustomerRepository;
import de.kontower.kontower.shared.persistence.DirectTransactionRunner;
import de.kontower.kontower.support.identity.TestCallers;
import java.time.LocalDate;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class GetCustomerServiceTest {

    private final InMemoryCustomerRepository repository = new InMemoryCustomerRepository();
    private final GetCustomerService service =
            new GetCustomerService(repository, new DirectTransactionRunner(repository));

    /** The rule alone: a refused caller gets "not found" before the repository is asked. */
    @Test
    void anotherCustomerGetsNotFound() {
        UUID customerId = UUID.randomUUID();

        assertThatThrownBy(() -> service.getCustomer(TestCallers.customer(UUID.randomUUID()), customerId))
                .isInstanceOfSatisfying(CustomerNotFoundException.class,
                        e -> assertThat(e.customerId()).isEqualTo(customerId));
    }

    @Test
    void returnsTheStoredCustomer() {
        Customer customer = Customer.restore(UUID.randomUUID(), CustomerNumber.of("1234567890"), "Ada",
                "Lovelace", LocalDate.of(1990, 5, 17), CustomerStatus.BLOCKED);
        repository.save(customer);

        Customer found = service.getCustomer(customer.id());

        assertThat(found).isEqualTo(customer);
        assertThat(found.status()).isEqualTo(CustomerStatus.BLOCKED);
    }

    @Test
    void unknownIdThrowsATypedExceptionWithTheId() {
        UUID unknownId = UUID.randomUUID();

        assertThatThrownBy(() -> service.getCustomer(unknownId))
                .isInstanceOfSatisfying(CustomerNotFoundException.class,
                        e -> assertThat(e.customerId()).isEqualTo(unknownId));
    }

    @Test
    void rejectsNull() {
        assertThatThrownBy(() -> service.getCustomer(null)).isInstanceOf(NullPointerException.class);
    }
}
