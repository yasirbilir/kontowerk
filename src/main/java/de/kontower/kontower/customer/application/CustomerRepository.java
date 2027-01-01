package de.kontower.kontower.customer.application;

import de.kontower.kontower.customer.domain.Customer;
import java.util.Optional;
import java.util.UUID;

/**
 * Port for storing customers. Implemented by an adapter in the infrastructure layer.
 */
public interface CustomerRepository {

    /**
     * Stores the customer. Saving a customer whose id is already stored replaces the stored status
     * of that same customer.
     *
     * @throws IllegalStateException if the customer number is already assigned to a different
     *                               customer, or the stored customer has a different number
     */
    void save(Customer customer);

    /** Returns the customer with the given id, or an empty {@code Optional} if none is stored. */
    Optional<Customer> findById(UUID id);
}
