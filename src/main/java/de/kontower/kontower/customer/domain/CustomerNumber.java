package de.kontower.kontower.customer.domain;

import java.util.Objects;

/**
 * Immutable customer number: exactly {@value #LENGTH} digits.
 * <p>
 * It identifies a customer towards people, e.g. on letters. The technical identity is
 * {@link Customer#id()}. Customer numbers are easy to guess, so knowing one never proves anything.
 */
public record CustomerNumber(String value) {

    public static final int LENGTH = 10;

    public CustomerNumber {
        Objects.requireNonNull(value, "customer number must not be null");
        if (value.length() != LENGTH || !value.chars().allMatch(c -> c >= '0' && c <= '9')) {
            throw new IllegalArgumentException("customer number must have exactly " + LENGTH + " digits");
        }
    }

    public static CustomerNumber of(String value) {
        return new CustomerNumber(value);
    }
}
