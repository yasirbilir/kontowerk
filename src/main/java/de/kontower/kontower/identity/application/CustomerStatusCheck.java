package de.kontower.kontower.identity.application;

import java.util.UUID;

/**
 * Port for the one thing a login needs to know about a customer. Only the adapter in the
 * infrastructure layer knows the customer module.
 */
public interface CustomerStatusCheck {

    /** Returns whether the customer exists and is active. Takes part in the caller's transaction. */
    boolean isActiveCustomer(UUID customerId);
}
