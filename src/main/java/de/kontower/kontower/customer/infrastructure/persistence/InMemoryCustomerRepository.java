package de.kontower.kontower.customer.infrastructure.persistence;

import de.kontower.kontower.customer.application.CustomerRepository;
import de.kontower.kontower.customer.domain.Customer;
import de.kontower.kontower.customer.domain.CustomerNumber;
import de.kontower.kontower.shared.persistence.InMemoryStore;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * In-memory {@link CustomerRepository} for development and tests. Not durable.
 * <p>
 * The second map plays the role of the unique constraint on the customer number. Customers are copied
 * when they are saved and when they are read, so only {@link #save} changes the stored state, as with
 * the PostgreSQL adapter, and copying the maps is enough for a {@link #snapshot}.
 */
public class InMemoryCustomerRepository implements CustomerRepository, InMemoryStore {

    private final Map<UUID, Customer> customersById = new HashMap<>();
    private final Map<CustomerNumber, UUID> customerIdsByNumber = new HashMap<>();

    @Override
    public synchronized void save(Customer customer) {
        Objects.requireNonNull(customer, "customer must not be null");

        UUID numberOwner = customerIdsByNumber.get(customer.customerNumber());
        if (numberOwner != null && !numberOwner.equals(customer.id())) {
            throw new IllegalStateException("customer number is already assigned to another customer: "
                    + customer.customerNumber().value());
        }
        Customer stored = customersById.get(customer.id());
        if (stored != null && !stored.customerNumber().equals(customer.customerNumber())) {
            throw new IllegalStateException(
                    "customer " + customer.id() + " is already stored with a different customer number");
        }

        customersById.put(customer.id(), copyOf(customer));
        customerIdsByNumber.put(customer.customerNumber(), customer.id());
    }

    @Override
    public synchronized Optional<Customer> findById(UUID id) {
        Objects.requireNonNull(id, "id must not be null");
        return Optional.ofNullable(customersById.get(id)).map(InMemoryCustomerRepository::copyOf);
    }

    @Override
    public synchronized Runnable snapshot() {
        Map<UUID, Customer> savedCustomers = Map.copyOf(customersById);
        Map<CustomerNumber, UUID> savedNumbers = Map.copyOf(customerIdsByNumber);
        return () -> restore(savedCustomers, savedNumbers);
    }

    private synchronized void restore(Map<UUID, Customer> savedCustomers, Map<CustomerNumber, UUID> savedNumbers) {
        customersById.clear();
        customersById.putAll(savedCustomers);
        customerIdsByNumber.clear();
        customerIdsByNumber.putAll(savedNumbers);
    }

    private static Customer copyOf(Customer customer) {
        return Customer.restore(customer.id(), customer.customerNumber(), customer.firstName(),
                customer.lastName(), customer.dateOfBirth(), customer.status());
    }
}
