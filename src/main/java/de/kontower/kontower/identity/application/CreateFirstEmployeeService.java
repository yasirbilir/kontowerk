package de.kontower.kontower.identity.application;

import de.kontower.kontower.identity.domain.Email;
import de.kontower.kontower.identity.domain.PasswordHash;
import de.kontower.kontower.identity.domain.RawPassword;
import de.kontower.kontower.identity.domain.User;
import de.kontower.kontower.shared.application.TransactionRunner;
import java.util.Objects;
import java.util.UUID;

/**
 * Use case: create the first employee, who cannot be created by another employee. Does nothing as soon
 * as there is any employee, so it cannot be used to add a second one or to reset a password.
 */
public class CreateFirstEmployeeService {

    private final UserRepository userRepository;
    private final PasswordHasher passwordHasher;
    private final TransactionRunner transactionRunner;

    public CreateFirstEmployeeService(UserRepository userRepository, PasswordHasher passwordHasher,
            TransactionRunner transactionRunner) {
        this.userRepository = Objects.requireNonNull(userRepository, "userRepository must not be null");
        this.passwordHasher = Objects.requireNonNull(passwordHasher, "passwordHasher must not be null");
        this.transactionRunner = Objects.requireNonNull(transactionRunner, "transactionRunner must not be null");
    }

    /**
     * @return whether the employee was created; false if there already was one
     * @throws EmailAlreadyUsedException if there is no employee, but a customer uses the email address
     */
    public boolean createFirstEmployee(Email email, RawPassword password) {
        Objects.requireNonNull(email, "email must not be null");
        Objects.requireNonNull(password, "password must not be null");

        PasswordHash passwordHash = passwordHasher.hash(password);
        User employee = User.createEmployee(UUID.randomUUID(), email, passwordHash);
        return transactionRunner.inTransaction(() -> userRepository.saveFirstEmployee(employee));
    }
}
