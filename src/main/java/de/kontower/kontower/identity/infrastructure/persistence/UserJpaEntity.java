package de.kontower.kontower.identity.infrastructure.persistence;

import de.kontower.kontower.identity.domain.Role;
import de.kontower.kontower.identity.domain.UserStatus;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.util.Objects;
import java.util.UUID;

/**
 * JPA mapping of the {@code app_user} table (Flyway migration {@code V6__create_app_user_table.sql}).
 * <p>
 * This is a persistence model without business rules; the domain model is
 * {@link de.kontower.kontower.identity.domain.User}. The customer is a plain id and not a JPA
 * relation, so the modules stay independent. The application assigns {@code id}. {@code version} is
 * managed by Hibernate for optimistic locking and is {@code null} until the row is first persisted,
 * which is how Hibernate recognizes a new row. Only {@code status} can change.
 */
@Entity
@Table(name = "app_user")
public class UserJpaEntity {

    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Column(name = "email", nullable = false, updatable = false, length = 254)
    private String email;

    @Column(name = "password_hash", nullable = false, updatable = false)
    private String passwordHash;

    @Enumerated(EnumType.STRING)
    @Column(name = "role", nullable = false, updatable = false, length = 16)
    private Role role;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 16)
    private UserStatus status;

    @Column(name = "customer_id", updatable = false)
    private UUID customerId;

    @Version
    @Column(name = "version", nullable = false)
    private Long version;

    /** Required by JPA; not for application code. */
    protected UserJpaEntity() {
    }

    /** @param customerId may be null */
    public UserJpaEntity(UUID id, String email, String passwordHash, Role role, UserStatus status, UUID customerId) {
        this.id = Objects.requireNonNull(id, "id must not be null");
        this.email = Objects.requireNonNull(email, "email must not be null");
        this.passwordHash = Objects.requireNonNull(passwordHash, "passwordHash must not be null");
        this.role = Objects.requireNonNull(role, "role must not be null");
        this.status = Objects.requireNonNull(status, "status must not be null");
        this.customerId = customerId;
    }

    public UUID getId() {
        return id;
    }

    public String getEmail() {
        return email;
    }

    public String getPasswordHash() {
        return passwordHash;
    }

    public Role getRole() {
        return role;
    }

    public UserStatus getStatus() {
        return status;
    }

    public UUID getCustomerId() {
        return customerId;
    }

    public Long getVersion() {
        return version;
    }

    /** Package-private: only the persistence adapter changes rows. */
    void updateStatus(UserStatus status) {
        this.status = Objects.requireNonNull(status, "status must not be null");
    }

    /** Identity is the application-assigned id, which is never null and never changes. */
    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        return o instanceof UserJpaEntity other && id != null && id.equals(other.getId());
    }

    @Override
    public int hashCode() {
        return Objects.hashCode(id);
    }

    /** Contains neither the email address nor the password hash. */
    @Override
    public String toString() {
        return "UserJpaEntity[id=" + id + ", role=" + role + ", status=" + status + ", version=" + version + "]";
    }
}
