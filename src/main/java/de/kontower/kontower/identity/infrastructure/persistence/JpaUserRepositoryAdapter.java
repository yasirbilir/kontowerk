package de.kontower.kontower.identity.infrastructure.persistence;

import de.kontower.kontower.identity.application.EmailAlreadyUsedException;
import de.kontower.kontower.identity.application.UserRepository;
import de.kontower.kontower.identity.domain.Email;
import de.kontower.kontower.identity.domain.Role;
import de.kontower.kontower.identity.domain.User;
import de.kontower.kontower.shared.persistence.ConstraintViolations;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.springframework.dao.DataIntegrityViolationException;

/**
 * PostgreSQL implementation of the {@link UserRepository} port. Behaves like
 * {@link InMemoryUserRepository}.
 * <p>
 * The unique constraints guard the email address and the customer, so this also holds under
 * concurrency. The adapter opens no transaction itself and flushes in {@link #save}, so that
 * constraint violations surface there and can be translated.
 */
public class JpaUserRepositoryAdapter implements UserRepository {

    /** Names of the unique constraints in {@code V6__create_app_user_table.sql}. */
    static final String EMAIL_UNIQUE_CONSTRAINT = "uk_app_user_email";
    static final String CUSTOMER_UNIQUE_CONSTRAINT = "uk_app_user_customer";

    private final SpringDataUserRepository repository;
    private final UserJpaMapper mapper;

    JpaUserRepositoryAdapter(SpringDataUserRepository repository, UserJpaMapper mapper) {
        this.repository = Objects.requireNonNull(repository, "repository must not be null");
        this.mapper = Objects.requireNonNull(mapper, "mapper must not be null");
    }

    @Override
    public void save(User user) {
        Objects.requireNonNull(user, "user must not be null");

        UserJpaEntity row = repository.findById(user.id())
                .map(stored -> updatedRow(stored, user))
                .orElseGet(() -> mapper.toEntity(user));

        try {
            repository.saveAndFlush(row);
        } catch (DataIntegrityViolationException e) {
            if (ConstraintViolations.violates(e, EMAIL_UNIQUE_CONSTRAINT)) {
                throw new EmailAlreadyUsedException();
            }
            if (ConstraintViolations.violates(e, CUSTOMER_UNIQUE_CONSTRAINT)) {
                throw new IllegalStateException("another user already belongs to this customer", e);
            }
            throw e;
        }
    }

    /**
     * The unique email address is not enough here: two instances could start with different addresses.
     * The lock makes the second one wait until the first has committed, and only then look for employees.
     */
    @Override
    public boolean saveFirstEmployee(User employee) {
        repository.lockFirstEmployee();
        if (repository.existsByRole(Role.EMPLOYEE)) {
            return false;
        }
        save(employee);
        return true;
    }

    @Override
    public Optional<User> findById(UUID id) {
        Objects.requireNonNull(id, "id must not be null");
        return repository.findById(id).map(mapper::toDomain);
    }

    @Override
    public Optional<User> findByEmail(Email email) {
        Objects.requireNonNull(email, "email must not be null");
        return repository.findByEmail(email.value()).map(mapper::toDomain);
    }

    /** Copies the status onto the stored row, which keeps its version. */
    private static UserJpaEntity updatedRow(UserJpaEntity stored, User user) {
        if (!stored.getEmail().equals(user.email().value())) {
            throw new IllegalStateException("user " + user.id() + " is already stored with a different email address");
        }
        stored.updateStatus(user.status());
        return stored;
    }
}
