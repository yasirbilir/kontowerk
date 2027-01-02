package de.kontower.kontower.shared.application;

import java.util.Objects;
import java.util.UUID;

/**
 * Who calls a use case: one particular employee, or one particular customer. Use cases use it to decide
 * whose data may be seen or changed, and {@link #userId()} to record who started an operation.
 * <p>
 * It is shared because several modules need it and none of them may know the identity module, which
 * creates it. The user id is only an identifier here: the class deliberately knows nothing else about
 * users, and nothing about passwords or tokens.
 */
public final class Caller {

    private final UUID userId;
    /** Null for an employee. */
    private final UUID customerId;

    private Caller(UUID userId, UUID customerId) {
        this.userId = Objects.requireNonNull(userId, "userId must not be null");
        this.customerId = customerId;
    }

    /** @param userId the logged-in user, not a customer */
    public static Caller employee(UUID userId) {
        return new Caller(userId, null);
    }

    /**
     * @param userId     the logged-in user
     * @param customerId the customer this user belongs to; it decides which data the caller owns
     */
    public static Caller customer(UUID userId, UUID customerId) {
        return new Caller(userId, Objects.requireNonNull(customerId, "customerId must not be null"));
    }

    /** The logged-in user. Only for recording who did something; it gives no access to anything. */
    public UUID userId() {
        return userId;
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
        return o instanceof Caller other && userId.equals(other.userId) && Objects.equals(customerId, other.customerId);
    }

    @Override
    public int hashCode() {
        return Objects.hash(userId, customerId);
    }

    @Override
    public String toString() {
        return "Caller[user=" + userId + (customerId == null ? ", employee]" : ", customer=" + customerId + "]");
    }
}
