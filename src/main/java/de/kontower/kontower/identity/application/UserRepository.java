package de.kontower.kontower.identity.application;

import de.kontower.kontower.identity.domain.Email;
import de.kontower.kontower.identity.domain.User;
import java.util.Optional;

/**
 * Port for storing users. Implemented by an adapter in the infrastructure layer.
 */
public interface UserRepository {

    /**
     * Stores the user. Saving a user whose id is already stored replaces the stored status of that
     * same user.
     *
     * @throws EmailAlreadyUsedException if a different user has the email address
     * @throws IllegalStateException     if a different user belongs to the same customer, or the stored
     *                                   user has a different email address
     */
    void save(User user);

    /** Returns the user with the given email address, or an empty {@code Optional} if none is stored. */
    Optional<User> findByEmail(Email email);
}
