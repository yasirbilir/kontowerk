package de.kontower.kontower.account.application;

/**
 * Thrown when an account cannot be opened because the customer does not exist or is not active.
 * <p>
 * The message is deliberately the same in both cases, so the response does not reveal whether a
 * customer exists or is blocked.
 */
public class CustomerNotEligibleException extends RuntimeException {

    public CustomerNotEligibleException() {
        super("the customer does not exist or is not active");
    }
}
