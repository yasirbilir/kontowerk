package de.kontower.kontower.customer.application;

import de.kontower.kontower.customer.domain.CustomerNumber;

/**
 * Port for allocating the number of a new customer.
 * <p>
 * Implementations must be atomic: no two calls, from any thread, return the same number. Numbers of
 * failed registrations are not given back, so gaps are normal.
 */
public interface CustomerNumberGenerator {

    CustomerNumber next();
}
