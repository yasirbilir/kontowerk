package de.kontower.kontower.customer.application;

import java.util.UUID;

/**
 * Thrown when a requested customer does not exist.
 */
public class CustomerNotFoundException extends RuntimeException {

    private final UUID customerId;

    public CustomerNotFoundException(UUID customerId) {
        super("customer " + customerId + " was not found");
        this.customerId = customerId;
    }

    public UUID customerId() {
        return customerId;
    }
}
