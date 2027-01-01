package de.kontower.kontower.customer.infrastructure.persistence;

import de.kontower.kontower.customer.application.CustomerRepository;
import de.kontower.kontower.customer.domain.Customer;
import de.kontower.kontower.shared.persistence.ConstraintViolations;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.springframework.dao.DataIntegrityViolationException;

/**
 * PostgreSQL implementation of the {@link CustomerRepository} port. Behaves like
 * {@link InMemoryCustomerRepository}.
 * <p>
 * The unique constraint {@value #NUMBER_UNIQUE_CONSTRAINT} guards the customer number, so this also
 * holds under concurrency. The adapter opens no transaction itself and flushes in {@link #save}, so
 * that constraint violations surface there and can be translated.
 */
public class JpaCustomerRepositoryAdapter implements CustomerRepository {

    /** Name of the unique constraint in {@code V4__create_customer_table.sql}. */
    static final String NUMBER_UNIQUE_CONSTRAINT = "uk_customer_customer_number";

    private final SpringDataCustomerRepository repository;
    private final CustomerJpaMapper mapper;

    JpaCustomerRepositoryAdapter(SpringDataCustomerRepository repository, CustomerJpaMapper mapper) {
        this.repository = Objects.requireNonNull(repository, "repository must not be null");
        this.mapper = Objects.requireNonNull(mapper, "mapper must not be null");
    }

    @Override
    public void save(Customer customer) {
        Objects.requireNonNull(customer, "customer must not be null");

        CustomerJpaEntity row = repository.findById(customer.id())
                .map(stored -> updatedRow(stored, customer))
                .orElseGet(() -> mapper.toEntity(customer));

        try {
            repository.saveAndFlush(row);
        } catch (DataIntegrityViolationException e) {
            if (ConstraintViolations.violates(e, NUMBER_UNIQUE_CONSTRAINT)) {
                throw new IllegalStateException("customer number is already assigned to another customer: "
                        + customer.customerNumber().value(), e);
            }
            throw e;
        }
    }

    @Override
    public Optional<Customer> findById(UUID id) {
        Objects.requireNonNull(id, "id must not be null");
        return repository.findById(id).map(mapper::toDomain);
    }

    /** Copies the status onto the stored row, which keeps its version. */
    private static CustomerJpaEntity updatedRow(CustomerJpaEntity stored, Customer customer) {
        if (!stored.getCustomerNumber().equals(customer.customerNumber().value())) {
            throw new IllegalStateException(
                    "customer " + customer.id() + " is already stored with a different customer number");
        }
        stored.updateStatus(customer.status());
        return stored;
    }
}
