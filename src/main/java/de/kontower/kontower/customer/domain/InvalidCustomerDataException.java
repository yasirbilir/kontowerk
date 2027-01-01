package de.kontower.kontower.customer.domain;

/**
 * Thrown when personal data of a customer breaks a domain rule, e.g. a date of birth in the future.
 * <p>
 * It has its own type so that callers can tell it apart from internal failures. The message is
 * written for clients and never contains the rejected value, because that is personal data.
 */
public class InvalidCustomerDataException extends IllegalArgumentException {

    public InvalidCustomerDataException(String message) {
        super(message);
    }
}
