package de.kontower.kontower.identity.application;

import java.time.LocalDate;
import java.util.UUID;

/**
 * Port for creating the customer a new user belongs to. Only the adapter in the infrastructure layer
 * knows the customer module.
 */
public interface CustomerRegistration {

    /**
     * Creates a new customer in the caller's transaction and returns its id.
     *
     * @throws de.kontower.kontower.identity.domain.InvalidRegistrationDataException
     *         if a name or the date of birth is invalid
     */
    UUID registerCustomer(String firstName, String lastName, LocalDate dateOfBirth);
}
