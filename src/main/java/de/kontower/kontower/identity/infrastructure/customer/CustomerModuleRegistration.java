package de.kontower.kontower.identity.infrastructure.customer;

import de.kontower.kontower.customer.application.CreateCustomerService;
import de.kontower.kontower.customer.domain.InvalidCustomerDataException;
import de.kontower.kontower.identity.application.CustomerRegistration;
import de.kontower.kontower.identity.domain.InvalidRegistrationDataException;
import java.time.LocalDate;
import java.util.Objects;
import java.util.UUID;

/**
 * {@link CustomerRegistration} backed by the customer module in the same application. It calls that
 * module's use case, never its repository or table. The use case joins the caller's transaction.
 */
public class CustomerModuleRegistration implements CustomerRegistration {

    private final CreateCustomerService createCustomerService;

    public CustomerModuleRegistration(CreateCustomerService createCustomerService) {
        this.createCustomerService =
                Objects.requireNonNull(createCustomerService, "createCustomerService must not be null");
    }

    @Override
    public UUID registerCustomer(String firstName, String lastName, LocalDate dateOfBirth) {
        try {
            return createCustomerService.createCustomer(firstName, lastName, dateOfBirth).id();
        } catch (InvalidCustomerDataException e) {
            // Its message is written for clients and contains no personal data.
            throw new InvalidRegistrationDataException(e.getMessage());
        }
    }
}
