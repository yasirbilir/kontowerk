package de.kontower.kontower.customer.application;

import de.kontower.kontower.customer.domain.Customer;
import de.kontower.kontower.shared.application.TransactionRunner;
import java.util.Objects;
import java.util.UUID;

/**
 * Use case: look up an existing customer by its id, in a read-only transaction of the
 * {@link TransactionRunner}.
 */
public class GetCustomerService {

    private final CustomerRepository customerRepository;
    private final TransactionRunner transactionRunner;

    public GetCustomerService(CustomerRepository customerRepository, TransactionRunner transactionRunner) {
        this.customerRepository = Objects.requireNonNull(customerRepository, "customerRepository must not be null");
        this.transactionRunner = Objects.requireNonNull(transactionRunner, "transactionRunner must not be null");
    }

    /**
     * @throws NullPointerException      if {@code customerId} is null
     * @throws CustomerNotFoundException if no customer with this id exists
     */
    public Customer getCustomer(UUID customerId) {
        Objects.requireNonNull(customerId, "customerId must not be null");
        return transactionRunner.inReadOnlyTransaction(() -> customerRepository.findById(customerId))
                .orElseThrow(() -> new CustomerNotFoundException(customerId));
    }
}
