package de.kontower.kontower.identity.application;

import de.kontower.kontower.identity.domain.User;
import de.kontower.kontower.identity.domain.UserStatus;
import de.kontower.kontower.shared.application.TransactionRunner;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * Use case: find a user who may use the application right now, in a read-only transaction.
 * <p>
 * A {@code LOCKED} user and the user of a customer who is not {@code ACTIVE} may not. This is the only
 * place with that rule. It is used at login and again for every request, so locking a user takes effect
 * with the next request and not when the access token expires.
 */
public class FindActiveUserService {

    private final UserRepository userRepository;
    private final CustomerStatusCheck customerStatusCheck;
    private final TransactionRunner transactionRunner;

    public FindActiveUserService(UserRepository userRepository, CustomerStatusCheck customerStatusCheck,
            TransactionRunner transactionRunner) {
        this.userRepository = Objects.requireNonNull(userRepository, "userRepository must not be null");
        this.customerStatusCheck = Objects.requireNonNull(customerStatusCheck, "customerStatusCheck must not be null");
        this.transactionRunner = Objects.requireNonNull(transactionRunner, "transactionRunner must not be null");
    }

    /** Returns the user, or an empty {@code Optional} if there is none or it may not use the application. */
    public Optional<User> findActiveUser(UUID userId) {
        Objects.requireNonNull(userId, "userId must not be null");
        return transactionRunner.inReadOnlyTransaction(() -> userRepository.findById(userId)
                .filter(user -> user.status() == UserStatus.ACTIVE)
                .filter(user -> user.customerId().map(customerStatusCheck::isActiveCustomer).orElse(true)));
    }
}
