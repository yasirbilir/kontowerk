package de.kontower.kontower.support.customer;

import de.kontower.kontower.customer.application.CreateCustomerService;
import de.kontower.kontower.customer.application.CustomerRepository;
import de.kontower.kontower.customer.domain.Customer;
import java.time.LocalDate;
import java.util.UUID;

/** Creates real customers for tests that need an account, because every account has an owner. */
public final class TestCustomers {

    private TestCustomers() {
    }

    /** Registers a new active customer and returns its id. */
    public static UUID newCustomer(CreateCustomerService createCustomerService) {
        return createCustomerService.createCustomer("Ada", "Lovelace", LocalDate.of(1990, 5, 17)).id();
    }

    /** Registers a new customer and blocks it; no use case can do that yet. */
    public static UUID newBlockedCustomer(CreateCustomerService createCustomerService,
            CustomerRepository customerRepository) {
        UUID id = newCustomer(createCustomerService);
        Customer customer = customerRepository.findById(id).orElseThrow();
        customer.block();
        customerRepository.save(customer);
        return id;
    }
}
