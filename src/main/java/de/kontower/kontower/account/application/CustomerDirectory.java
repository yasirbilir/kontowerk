package de.kontower.kontower.account.application;

import java.util.UUID;

/**
 * Port for what the account module needs to know about customers. It exposes no customer data, so
 * the use cases stay independent of the customer module; only the adapter in the infrastructure
 * layer knows that module.
 */
public interface CustomerDirectory {

    /**
     * Returns whether a customer with this id exists and is active. An unknown and a blocked
     * customer both give {@code false}. Takes part in the caller's transaction.
     */
    boolean isActiveCustomer(UUID customerId);
}
