package de.kontower.kontower.account.infrastructure.customer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.kontower.kontower.customer.application.CreateCustomerService;
import de.kontower.kontower.customer.application.GetCustomerService;
import de.kontower.kontower.customer.domain.Customer;
import de.kontower.kontower.customer.infrastructure.persistence.InMemoryCustomerNumberGenerator;
import de.kontower.kontower.customer.infrastructure.persistence.InMemoryCustomerRepository;
import de.kontower.kontower.shared.persistence.DirectTransactionRunner;
import de.kontower.kontower.support.customer.TestCustomers;
import java.time.Clock;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class CustomerModuleDirectoryTest {

    private final InMemoryCustomerRepository repository = new InMemoryCustomerRepository();
    private final DirectTransactionRunner transactions = new DirectTransactionRunner(repository);
    private final CreateCustomerService createCustomerService = new CreateCustomerService(
            repository, new InMemoryCustomerNumberGenerator(), transactions, Clock.systemUTC());
    private final CustomerModuleDirectory directory =
            new CustomerModuleDirectory(new GetCustomerService(repository, transactions));

    @Test
    void activeCustomerIsActive() {
        assertThat(directory.isActiveCustomer(TestCustomers.newCustomer(createCustomerService))).isTrue();
    }

    @Test
    void blockedCustomerIsNotActiveUntilUnblocked() {
        UUID id = TestCustomers.newBlockedCustomer(createCustomerService, repository);
        assertThat(directory.isActiveCustomer(id)).isFalse();

        Customer customer = repository.findById(id).orElseThrow();
        customer.unblock();
        repository.save(customer);

        assertThat(directory.isActiveCustomer(id)).isTrue();
    }

    @Test
    void unknownCustomerIsNotActive() {
        assertThat(directory.isActiveCustomer(UUID.randomUUID())).isFalse();
    }

    @Test
    void nullArgumentsAreRejected() {
        assertThatThrownBy(() -> directory.isActiveCustomer(null)).isInstanceOf(NullPointerException.class)
                .hasMessage("customerId must not be null");
        assertThatThrownBy(() -> new CustomerModuleDirectory(null)).isInstanceOf(NullPointerException.class)
                .hasMessage("getCustomerService must not be null");
    }
}
