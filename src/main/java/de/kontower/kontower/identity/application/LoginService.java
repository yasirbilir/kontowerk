package de.kontower.kontower.identity.application;

import de.kontower.kontower.identity.domain.Email;
import de.kontower.kontower.identity.domain.PasswordHash;
import de.kontower.kontower.identity.domain.RawPassword;
import de.kontower.kontower.identity.domain.User;
import de.kontower.kontower.shared.application.TransactionRunner;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * Use case: log in with email address and password.
 * <p>
 * The limit is checked first, because checking a password is slow on purpose and could otherwise be
 * used to overload the server. The password is checked outside of a transaction for the same reason.
 * For an unknown address a password is checked too, so that the response time does not reveal whether
 * the address is registered.
 */
public class LoginService {

    private final UserRepository userRepository;
    private final FindActiveUserService findActiveUserService;
    private final PasswordHasher passwordHasher;
    private final TokenIssuer tokenIssuer;
    private final LoginAttempts loginAttempts;
    private final TransactionRunner transactionRunner;
    /** Made by the same hasher, so checking it takes as long as checking the hash of a real user. */
    private final PasswordHash hashOfNobody;

    public LoginService(UserRepository userRepository, FindActiveUserService findActiveUserService,
            PasswordHasher passwordHasher, TokenIssuer tokenIssuer, LoginAttempts loginAttempts,
            TransactionRunner transactionRunner) {
        this.userRepository = Objects.requireNonNull(userRepository, "userRepository must not be null");
        this.findActiveUserService =
                Objects.requireNonNull(findActiveUserService, "findActiveUserService must not be null");
        this.passwordHasher = Objects.requireNonNull(passwordHasher, "passwordHasher must not be null");
        this.tokenIssuer = Objects.requireNonNull(tokenIssuer, "tokenIssuer must not be null");
        this.loginAttempts = Objects.requireNonNull(loginAttempts, "loginAttempts must not be null");
        this.transactionRunner = Objects.requireNonNull(transactionRunner, "transactionRunner must not be null");
        this.hashOfNobody = passwordHasher.hash(new RawPassword(UUID.randomUUID().toString()));
    }

    /**
     * @param password      as typed; it is not checked against the rules for new passwords
     * @param clientAddress network address of the client, used only to limit attempts
     * @throws TooManyLoginAttemptsException if too many attempts failed
     * @throws LoginFailedException          if the user is unknown, the password is wrong, the user is
     *                                       locked or its customer is not active
     */
    public AccessToken login(Email email, String password, String clientAddress) {
        Objects.requireNonNull(email, "email must not be null");
        Objects.requireNonNull(password, "password must not be null");
        Objects.requireNonNull(clientAddress, "clientAddress must not be null");

        loginAttempts.begin(email, clientAddress);

        Optional<User> user = transactionRunner.inReadOnlyTransaction(() -> userRepository.findByEmail(email));
        boolean passwordMatches =
                passwordHasher.matches(password, user.map(User::passwordHash).orElse(hashOfNobody));
        UUID userId = user.filter(found -> passwordMatches)
                .flatMap(found -> findActiveUserService.findActiveUser(found.id()))
                .map(User::id)
                .orElseThrow(LoginFailedException::new);

        loginAttempts.succeeded(email, clientAddress);
        return tokenIssuer.issue(userId);
    }
}
