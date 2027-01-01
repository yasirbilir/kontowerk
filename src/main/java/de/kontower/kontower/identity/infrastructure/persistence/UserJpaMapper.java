package de.kontower.kontower.identity.infrastructure.persistence;

import de.kontower.kontower.identity.domain.Email;
import de.kontower.kontower.identity.domain.PasswordHash;
import de.kontower.kontower.identity.domain.User;
import java.util.Objects;

/**
 * Converts between the domain {@link User} and its persistence model {@link UserJpaEntity}.
 * <p>
 * The domain is rebuilt with {@link User#restore}, so its rules also apply to data read from the
 * database. {@code version} is a persistence concern: {@link #toEntity} returns a new row without one.
 */
final class UserJpaMapper {

    UserJpaEntity toEntity(User user) {
        Objects.requireNonNull(user, "user must not be null");
        return new UserJpaEntity(
                user.id(),
                user.email().value(),
                user.passwordHash().value(),
                user.role(),
                user.status(),
                user.customerId().orElse(null));
    }

    User toDomain(UserJpaEntity entity) {
        Objects.requireNonNull(entity, "entity must not be null");
        return User.restore(
                entity.getId(),
                new Email(entity.getEmail()),
                new PasswordHash(entity.getPasswordHash()),
                entity.getRole(),
                entity.getCustomerId(),
                entity.getStatus());
    }
}
