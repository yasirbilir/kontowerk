package de.kontower.kontower.identity.domain;

/** What a user is to the bank. A {@code CUSTOMER} belongs to a customer, an {@code EMPLOYEE} never does. */
public enum Role {
    CUSTOMER,
    EMPLOYEE
}
