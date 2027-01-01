package de.kontower.kontower.identity.domain;

/**
 * Thrown when data entered for a registration breaks a rule, e.g. a password that is too short.
 * <p>
 * The message is written for clients and never contains the rejected value, because that can be a
 * password or personal data.
 */
public class InvalidRegistrationDataException extends IllegalArgumentException {

    public InvalidRegistrationDataException(String message) {
        super(message);
    }
}
