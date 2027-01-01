package de.kontower.kontower.customer.api.response;

import de.kontower.kontower.customer.domain.Customer;
import java.time.LocalDate;
import java.util.UUID;

/**
 * HTTP representation of a customer. Decouples the JSON contract from the domain model.
 */
public record CustomerResponse(
        UUID customerId,
        String customerNumber,
        String firstName,
        String lastName,
        LocalDate dateOfBirth,
        String status) {

    public static CustomerResponse from(Customer customer) {
        return new CustomerResponse(
                customer.id(),
                customer.customerNumber().value(),
                customer.firstName(),
                customer.lastName(),
                customer.dateOfBirth(),
                customer.status().name());
    }
}
