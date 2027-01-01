package de.kontower.kontower.support.identity;

import de.kontower.kontower.identity.application.TokenIssuer;
import de.kontower.kontower.identity.application.UserRepository;
import de.kontower.kontower.identity.domain.Email;
import de.kontower.kontower.identity.domain.PasswordHash;
import de.kontower.kontower.identity.domain.Role;
import de.kontower.kontower.identity.domain.User;
import de.kontower.kontower.identity.domain.UserStatus;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

/**
 * Real users with real access tokens for API tests, so that these tests go through the complete security
 * configuration. Only the password check is left out. Use it as
 * {@code mockMvc.perform(get(...).with(logins.employee()))}.
 */
public final class TestLogins {

    /** Not the hash of any password; these users cannot log in with one. */
    private static final PasswordHash UNUSABLE = new PasswordHash("{bcrypt}unusable");

    private final UserRepository users;
    private final TokenIssuer tokenIssuer;
    private final Map<UUID, String> tokensByCustomer = new ConcurrentHashMap<>();
    private String employeeToken;

    public TestLogins(UserRepository users, TokenIssuer tokenIssuer) {
        this.users = users;
        this.tokenIssuer = tokenIssuer;
    }

    public synchronized RequestPostProcessor employee() {
        if (employeeToken == null) {
            employeeToken = tokenOf(User.restore(
                    UUID.randomUUID(), newEmail(), UNUSABLE, Role.EMPLOYEE, null, UserStatus.ACTIVE));
        }
        return bearer(employeeToken);
    }

    /** Logs in the user of this customer, who must exist and have no user yet. */
    public RequestPostProcessor customer(UUID customerId) {
        return bearer(tokensByCustomer.computeIfAbsent(customerId,
                id -> tokenOf(User.registerCustomer(UUID.randomUUID(), newEmail(), UNUSABLE, id))));
    }

    public static RequestPostProcessor bearer(String token) {
        return request -> {
            request.addHeader("Authorization", "Bearer " + token);
            return request;
        };
    }

    private String tokenOf(User user) {
        users.save(user);
        return tokenIssuer.issue(user.id()).value();
    }

    private static Email newEmail() {
        return new Email(UUID.randomUUID() + "@example.de");
    }
}
