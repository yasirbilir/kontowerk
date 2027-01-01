package de.kontower.kontower.customer.infrastructure.persistence;

import de.kontower.kontower.customer.domain.Customer;
import de.kontower.kontower.customer.domain.CustomerNumber;
import java.util.Objects;

/**
 * Converts between the domain {@link Customer} and its persistence model {@link CustomerJpaEntity}.
 * <p>
 * The domain is rebuilt with {@link Customer#restore}, so its rules also apply to data read from the
 * database. {@code version} is a persistence concern: {@link #toEntity} returns a new row without one.
 */
final class CustomerJpaMapper {

    CustomerJpaEntity toEntity(Customer customer) {
        Objects.requireNonNull(customer, "customer must not be null");
        return new CustomerJpaEntity(
                customer.id(),
                customer.customerNumber().value(),
                customer.firstName(),
                customer.lastName(),
                customer.dateOfBirth(),
                customer.status());
    }

    Customer toDomain(CustomerJpaEntity entity) {
        Objects.requireNonNull(entity, "entity must not be null");
        return Customer.restore(
                entity.getId(),
                CustomerNumber.of(entity.getCustomerNumber()),
                entity.getFirstName(),
                entity.getLastName(),
                entity.getDateOfBirth(),
                entity.getStatus());
    }
}
