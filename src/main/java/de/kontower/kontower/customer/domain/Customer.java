package de.kontower.kontower.customer.domain;

import java.time.LocalDate;
import java.util.Objects;
import java.util.UUID;

/**
 * Customer of the bank. Every customer is an individual; companies are not supported yet.
 * <p>
 * Identity is defined solely by {@link #id()}. Only {@code status} changes, through
 * {@link #block} and {@link #unblock}. A customer knows neither its accounts nor a login: both refer
 * to the customer, so a customer can exist without them.
 * <p>
 * {@link #register} creates a new customer, {@link #restore} rebuilds a stored one. Null arguments
 * throw {@link NullPointerException}; invalid personal data throws
 * {@link InvalidCustomerDataException}.
 */
public final class Customer {

    public static final int MAX_NAME_LENGTH = 100;

    /** Plausibility limit that catches typing errors such as the year 0199. */
    public static final LocalDate EARLIEST_DATE_OF_BIRTH = LocalDate.of(1900, 1, 1);

    private final UUID id;
    private final CustomerNumber customerNumber;
    private final String firstName;
    private final String lastName;
    private final LocalDate dateOfBirth;
    private CustomerStatus status;

    private Customer(UUID id, CustomerNumber customerNumber, String firstName, String lastName,
            LocalDate dateOfBirth, CustomerStatus status) {
        this.id = Objects.requireNonNull(id, "id must not be null");
        this.customerNumber = Objects.requireNonNull(customerNumber, "customerNumber must not be null");
        this.firstName = validName(firstName, "firstName");
        this.lastName = validName(lastName, "lastName");
        this.dateOfBirth = Objects.requireNonNull(dateOfBirth, "dateOfBirth must not be null");
        this.status = Objects.requireNonNull(status, "status must not be null");
        if (dateOfBirth.isBefore(EARLIEST_DATE_OF_BIRTH)) {
            throw new InvalidCustomerDataException("dateOfBirth must not be before " + EARLIEST_DATE_OF_BIRTH);
        }
    }

    /**
     * Creates a new {@code ACTIVE} customer. Surrounding whitespace of the names is removed.
     *
     * @param today the current date; the domain does not read the clock itself
     * @throws InvalidCustomerDataException if a name is blank, too long or contains control
     *                                      characters, or if the date of birth is after {@code today}
     *                                      or before {@link #EARLIEST_DATE_OF_BIRTH}
     */
    public static Customer register(UUID id, CustomerNumber customerNumber, String firstName, String lastName,
            LocalDate dateOfBirth, LocalDate today) {
        Objects.requireNonNull(today, "today must not be null");
        Customer customer =
                new Customer(id, customerNumber, firstName, lastName, dateOfBirth, CustomerStatus.ACTIVE);
        if (dateOfBirth.isAfter(today)) {
            throw new InvalidCustomerDataException("dateOfBirth must not be in the future");
        }
        return customer;
    }

    /**
     * Rebuilds a stored customer in any status. All rules are checked again except the one that needs
     * the current date: it held at registration and cannot be broken by time passing.
     */
    public static Customer restore(UUID id, CustomerNumber customerNumber, String firstName, String lastName,
            LocalDate dateOfBirth, CustomerStatus status) {
        return new Customer(id, customerNumber, firstName, lastName, dateOfBirth, status);
    }

    /** Blocks the customer. Does nothing if the customer is already blocked. */
    public void block() {
        status = CustomerStatus.BLOCKED;
    }

    /** Makes a blocked customer active again. Does nothing if the customer is already active. */
    public void unblock() {
        status = CustomerStatus.ACTIVE;
    }

    public UUID id() {
        return id;
    }

    public CustomerNumber customerNumber() {
        return customerNumber;
    }

    public String firstName() {
        return firstName;
    }

    public String lastName() {
        return lastName;
    }

    public LocalDate dateOfBirth() {
        return dateOfBirth;
    }

    public CustomerStatus status() {
        return status;
    }

    private static String validName(String value, String field) {
        String name = Objects.requireNonNull(value, field + " must not be null").strip();
        if (name.isEmpty()) {
            throw new InvalidCustomerDataException(field + " must not be blank");
        }
        if (name.length() > MAX_NAME_LENGTH) {
            throw new InvalidCustomerDataException(
                    field + " must not be longer than " + MAX_NAME_LENGTH + " characters");
        }
        // Neither is part of a name, and PostgreSQL cannot store NUL or half of a surrogate pair.
        if (name.codePoints().anyMatch(
                c -> Character.isISOControl(c) || Character.getType(c) == Character.SURROGATE)) {
            throw new InvalidCustomerDataException(field + " contains invalid characters");
        }
        return name;
    }

    @Override
    public boolean equals(Object o) {
        return this == o || (o instanceof Customer other && id.equals(other.id));
    }

    @Override
    public int hashCode() {
        return id.hashCode();
    }

    /** Contains no personal data, so that a customer can be logged safely. */
    @Override
    public String toString() {
        return "Customer[id=" + id + ", status=" + status + "]";
    }
}
