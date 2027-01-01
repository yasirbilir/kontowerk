package de.kontower.kontower.customer.api.request;

import de.kontower.kontower.customer.domain.Customer;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;

/**
 * HTTP request body for {@code POST /customers}. The allowed range of the date of birth is checked by
 * the domain, because it depends on the current date at the bank, not on the server's time zone.
 *
 * @param dateOfBirth ISO 8601 date, e.g. {@code 1990-05-17}
 */
public record CreateCustomerRequest(
        @NotBlank @Size(max = Customer.MAX_NAME_LENGTH) String firstName,
        @NotBlank @Size(max = Customer.MAX_NAME_LENGTH) String lastName,
        @NotNull LocalDate dateOfBirth) {
}
