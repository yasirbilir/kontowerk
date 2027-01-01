package de.kontower.kontower.identity.infrastructure.persistence;

import de.kontower.kontower.identity.application.EmailAlreadyUsedException;
import de.kontower.kontower.identity.application.UserRepository;
import de.kontower.kontower.identity.domain.Email;
import de.kontower.kontower.identity.domain.Role;
import de.kontower.kontower.identity.domain.User;
import de.kontower.kontower.shared.persistence.InMemoryStore;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * In-memory {@link UserRepository} for development and tests. Not durable.
 * <p>
 * It checks the same unique values as the PostgreSQL table, in the same order. Users are copied when
 * they are saved and when they are read, so only {@link #save} changes the stored state and copying the
 * map is enough for a {@link #snapshot}.
 */
public class InMemoryUserRepository implements UserRepository, InMemoryStore {

    private final Map<UUID, User> usersById = new HashMap<>();

    @Override
    public synchronized void save(User user) {
        Objects.requireNonNull(user, "user must not be null");

        User stored = usersById.get(user.id());
        if (stored != null && !stored.email().equals(user.email())) {
            throw new IllegalStateException("user " + user.id() + " is already stored with a different email address");
        }
        for (User other : usersById.values()) {
            if (!other.equals(user) && other.email().equals(user.email())) {
                throw new EmailAlreadyUsedException();
            }
        }
        for (User other : usersById.values()) {
            if (!other.equals(user) && user.customerId().isPresent() && other.customerId().equals(user.customerId())) {
                throw new IllegalStateException("another user already belongs to this customer");
            }
        }

        // Like the PostgreSQL adapter: only the status of a stored user changes.
        usersById.put(user.id(), copyOf(stored == null ? user : stored, user));
    }

    @Override
    public synchronized boolean saveFirstEmployee(User employee) {
        if (usersById.values().stream().anyMatch(user -> user.role() == Role.EMPLOYEE)) {
            return false;
        }
        save(employee);
        return true;
    }

    @Override
    public synchronized Optional<User> findById(UUID id) {
        Objects.requireNonNull(id, "id must not be null");
        return Optional.ofNullable(usersById.get(id)).map(user -> copyOf(user, user));
    }

    @Override
    public synchronized Optional<User> findByEmail(Email email) {
        Objects.requireNonNull(email, "email must not be null");
        return usersById.values().stream()
                .filter(user -> user.email().equals(email))
                .findFirst()
                .map(user -> copyOf(user, user));
    }

    @Override
    public synchronized Runnable snapshot() {
        Map<UUID, User> savedUsers = Map.copyOf(usersById);
        return () -> restore(savedUsers);
    }

    private synchronized void restore(Map<UUID, User> savedUsers) {
        usersById.clear();
        usersById.putAll(savedUsers);
    }

    private static User copyOf(User user, User statusSource) {
        return User.restore(user.id(), user.email(), user.passwordHash(), user.role(),
                user.customerId().orElse(null), statusSource.status());
    }
}
