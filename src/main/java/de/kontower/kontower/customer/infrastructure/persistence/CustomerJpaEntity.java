package de.kontower.kontower.customer.infrastructure.persistence;

import de.kontower.kontower.customer.domain.CustomerStatus;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.time.LocalDate;
import java.util.Objects;
import java.util.UUID;

/**
 * JPA mapping of the {@code customer} table (Flyway migration {@code V4__create_customer_table.sql}).
 * <p>
 * This is a persistence model without business rules; the domain model is
 * {@link de.kontower.kontower.customer.domain.Customer}. The application assigns {@code id}.
 * {@code version} is managed by Hibernate for optimistic locking and is {@code null} until the row is
 * first persisted, which is how Hibernate recognizes a new row. Only {@code status} can change.
 */
@Entity
@Table(name = "customer")
public class CustomerJpaEntity {

    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Column(name = "customer_number", nullable = false, updatable = false, length = 10)
    private String customerNumber;

    @Column(name = "first_name", nullable = false, updatable = false, length = 100)
    private String firstName;

    @Column(name = "last_name", nullable = false, updatable = false, length = 100)
    private String lastName;

    @Column(name = "date_of_birth", nullable = false, updatable = false)
    private LocalDate dateOfBirth;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 16)
    private CustomerStatus status;

    @Version
    @Column(name = "version", nullable = false)
    private Long version;

    /** Required by JPA; not for application code. */
    protected CustomerJpaEntity() {
    }

    public CustomerJpaEntity(UUID id, String customerNumber, String firstName, String lastName,
            LocalDate dateOfBirth, CustomerStatus status) {
        this.id = Objects.requireNonNull(id, "id must not be null");
        this.customerNumber = Objects.requireNonNull(customerNumber, "customerNumber must not be null");
        this.firstName = Objects.requireNonNull(firstName, "firstName must not be null");
        this.lastName = Objects.requireNonNull(lastName, "lastName must not be null");
        this.dateOfBirth = Objects.requireNonNull(dateOfBirth, "dateOfBirth must not be null");
        this.status = Objects.requireNonNull(status, "status must not be null");
    }

    public UUID getId() {
        return id;
    }

    public String getCustomerNumber() {
        return customerNumber;
    }

    public String getFirstName() {
        return firstName;
    }

    public String getLastName() {
        return lastName;
    }

    public LocalDate getDateOfBirth() {
        return dateOfBirth;
    }

    public CustomerStatus getStatus() {
        return status;
    }

    public Long getVersion() {
        return version;
    }

    /** Package-private: only the persistence adapter changes rows. */
    void updateStatus(CustomerStatus status) {
        this.status = Objects.requireNonNull(status, "status must not be null");
    }

    /** Identity is the application-assigned id, which is never null and never changes. */
    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        return o instanceof CustomerJpaEntity other && id != null && id.equals(other.getId());
    }

    @Override
    public int hashCode() {
        return Objects.hashCode(id);
    }

    /** Contains no personal data. */
    @Override
    public String toString() {
        return "CustomerJpaEntity[id=" + id + ", status=" + status + ", version=" + version + "]";
    }
}
