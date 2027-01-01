package de.kontower.kontower.shared.application;

import java.util.Objects;
import java.util.UUID;

/**
 * Who calls a use case: an employee, or one particular customer. Use cases use it to decide whose data
 * may be seen or changed.
 * <p>
 * It is shared because several modules need it and none of them may know the identity module, which
 * creates it. It deliberately says nothing about users, passwords or tokens.
 */
public final class Caller {

    private static final Caller EMPLOYEE = new Caller(null);

    /** Null for an employee. */
    private final UUID customerId;

    private Caller(UUID customerId) {
        this.customerId = customerId;
    }

    public static Caller employee() {
        return EMPLOYEE;
    }

    public static Caller customer(UUID customerId) {
        return new Caller(Objects.requireNonNull(customerId, "customerId must not be null"));
    }

    /** Whether the caller is this customer. Never true for an employee. */
    public boolean isCustomer(UUID customerId) {
        Objects.requireNonNull(customerId, "customerId must not be null");
        return customerId.equals(this.customerId);
    }

    /** Whether the caller may see and manage what belongs to this customer: the customer or any employee. */
    public boolean mayAccess(UUID customerId) {
        return isCustomer(customerId) || this.customerId == null;
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof Caller other && Objects.equals(customerId, other.customerId);
    }

    @Override
    public int hashCode() {
        return Objects.hashCode(customerId);
    }

    @Override
    public String toString() {
        return customerId == null ? "Caller[employee]" : "Caller[customer=" + customerId + "]";
    }
}
