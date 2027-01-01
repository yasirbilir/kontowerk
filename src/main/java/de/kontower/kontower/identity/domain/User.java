package de.kontower.kontower.identity.domain;

import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * Somebody who can log in. A user is not a customer: it refers to one by id, and a customer can exist
 * without a user.
 * <p>
 * A {@link Role#CUSTOMER} always belongs to a customer, an {@link Role#EMPLOYEE} never does. Identity
 * is defined solely by {@link #id()}. Only {@code status} changes, through {@link #lock} and
 * {@link #unlock}.
 * <p>
 * {@link #registerCustomer} and {@link #createEmployee} create a new user, {@link #restore} rebuilds a stored one.
 */
public final class User {

    private final UUID id;
    private final Email email;
    private final PasswordHash passwordHash;
    private final Role role;
    private final UUID customerId;
    private UserStatus status;

    private User(UUID id, Email email, PasswordHash passwordHash, Role role, UUID customerId, UserStatus status) {
        this.id = Objects.requireNonNull(id, "id must not be null");
        this.email = Objects.requireNonNull(email, "email must not be null");
        this.passwordHash = Objects.requireNonNull(passwordHash, "passwordHash must not be null");
        this.role = Objects.requireNonNull(role, "role must not be null");
        this.customerId = customerId;
        this.status = Objects.requireNonNull(status, "status must not be null");
        if ((role == Role.CUSTOMER) != (customerId != null)) {
            throw new IllegalArgumentException(role == Role.CUSTOMER
                    ? "a CUSTOMER user must belong to a customer"
                    : "an EMPLOYEE user must not belong to a customer");
        }
    }

    /** Creates a new {@code ACTIVE} user with the role {@code CUSTOMER} for the given customer. */
    public static User registerCustomer(UUID id, Email email, PasswordHash passwordHash, UUID customerId) {
        return new User(id, email, passwordHash, Role.CUSTOMER, customerId, UserStatus.ACTIVE);
    }

    /** Creates a new {@code ACTIVE} user with the role {@code EMPLOYEE}. */
    public static User createEmployee(UUID id, Email email, PasswordHash passwordHash) {
        return new User(id, email, passwordHash, Role.EMPLOYEE, null, UserStatus.ACTIVE);
    }

    /**
     * Rebuilds a stored user.
     *
     * @param customerId the customer, or null for an {@code EMPLOYEE}
     * @throws IllegalArgumentException if role and customer do not fit together
     */
    public static User restore(UUID id, Email email, PasswordHash passwordHash, Role role, UUID customerId,
            UserStatus status) {
        return new User(id, email, passwordHash, role, customerId, status);
    }

    /** Locks the user. Does nothing if the user is already locked. */
    public void lock() {
        status = UserStatus.LOCKED;
    }

    /** Makes a locked user active again. Does nothing if the user is already active. */
    public void unlock() {
        status = UserStatus.ACTIVE;
    }

    public UUID id() {
        return id;
    }

    public Email email() {
        return email;
    }

    public PasswordHash passwordHash() {
        return passwordHash;
    }

    public Role role() {
        return role;
    }

    /** The customer this user belongs to; empty for an {@code EMPLOYEE}. */
    public Optional<UUID> customerId() {
        return Optional.ofNullable(customerId);
    }

    public UserStatus status() {
        return status;
    }

    @Override
    public boolean equals(Object o) {
        return this == o || (o instanceof User other && id.equals(other.id));
    }

    @Override
    public int hashCode() {
        return id.hashCode();
    }

    /** Contains neither the email address nor the password hash, so that a user can be logged safely. */
    @Override
    public String toString() {
        return "User[id=" + id + ", role=" + role + ", status=" + status + "]";
    }
}
