package de.kontower.kontower.identity.application;

import de.kontower.kontower.identity.domain.Email;
import de.kontower.kontower.identity.domain.InvalidRegistrationDataException;
import de.kontower.kontower.identity.domain.PasswordHash;
import de.kontower.kontower.identity.domain.RawPassword;
import de.kontower.kontower.identity.domain.User;
import de.kontower.kontower.shared.application.TransactionRunner;
import java.time.LocalDate;
import java.util.Objects;
import java.util.UUID;

/**
 * Use case: somebody registers themselves. Creates a new customer and a user who belongs to it, in one
 * read-write transaction of the {@link TransactionRunner}: both are stored or neither.
 * <p>
 * The role is always {@code CUSTOMER}; there is no parameter for it. The password is hashed before the
 * transaction starts, because hashing is slow on purpose and must not hold a database connection or
 * the lock of the in-memory profile.
 */
public class RegisterCustomerUserService {

    private final UserRepository userRepository;
    private final CustomerRegistration customerRegistration;
    private final PasswordHasher passwordHasher;
    private final TransactionRunner transactionRunner;

    public RegisterCustomerUserService(UserRepository userRepository, CustomerRegistration customerRegistration,
            PasswordHasher passwordHasher, TransactionRunner transactionRunner) {
        this.userRepository = Objects.requireNonNull(userRepository, "userRepository must not be null");
        this.customerRegistration =
                Objects.requireNonNull(customerRegistration, "customerRegistration must not be null");
        this.passwordHasher = Objects.requireNonNull(passwordHasher, "passwordHasher must not be null");
        this.transactionRunner = Objects.requireNonNull(transactionRunner, "transactionRunner must not be null");
    }

    /**
     * Registers a new {@code ACTIVE} user together with a new customer.
     *
     * @throws NullPointerException             if an argument is null
     * @throws InvalidRegistrationDataException if a name or the date of birth is invalid
     * @throws EmailAlreadyUsedException        if the email address is already used, also when another
     *                                          registration with it finishes first
     */
    public User register(Email email, RawPassword password, String firstName, String lastName,
            LocalDate dateOfBirth) {
        Objects.requireNonNull(email, "email must not be null");
        Objects.requireNonNull(password, "password must not be null");
        Objects.requireNonNull(firstName, "firstName must not be null");
        Objects.requireNonNull(lastName, "lastName must not be null");
        Objects.requireNonNull(dateOfBirth, "dateOfBirth must not be null");

        PasswordHash passwordHash = passwordHasher.hash(password);

        return transactionRunner.inTransaction(() -> {
            // Checked first, so that a used address normally creates no customer and uses no customer number.
            if (userRepository.findByEmail(email).isPresent()) {
                throw new EmailAlreadyUsedException();
            }
            UUID customerId = customerRegistration.registerCustomer(firstName, lastName, dateOfBirth);
            User user = User.registerCustomer(UUID.randomUUID(), email, passwordHash, customerId);
            userRepository.save(user);
            return user;
        });
    }
}
