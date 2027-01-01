package de.kontower.kontower.identity.application;

import de.kontower.kontower.identity.domain.Email;
import de.kontower.kontower.identity.domain.User;
import java.util.Optional;
import java.util.UUID;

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

    /**
     * Stores the employee only if there is no employee yet, whatever its status. Check and save are one
     * step: of several calls at the same time, also from several instances of the application, only one
     * stores its employee. Must be called in a read-write transaction.
     *
     * @return whether the employee was stored
     * @throws EmailAlreadyUsedException if it would be the first employee, but a customer has the address
     */
    boolean saveFirstEmployee(User employee);

    /** Returns the user with the given id, or an empty {@code Optional} if none is stored. */
    Optional<User> findById(UUID id);

    /** Returns the user with the given email address, or an empty {@code Optional} if none is stored. */
    Optional<User> findByEmail(Email email);
}
