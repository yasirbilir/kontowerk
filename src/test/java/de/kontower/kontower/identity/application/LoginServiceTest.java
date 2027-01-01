package de.kontower.kontower.identity.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.kontower.kontower.identity.domain.Email;
import de.kontower.kontower.identity.domain.PasswordHash;
import de.kontower.kontower.identity.domain.RawPassword;
import de.kontower.kontower.identity.domain.Role;
import de.kontower.kontower.identity.domain.User;
import de.kontower.kontower.identity.domain.UserStatus;
import de.kontower.kontower.shared.application.TransactionRunner;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;
import org.junit.jupiter.api.Test;

/** {@link LoginService} together with {@link FindActiveUserService}; every port records its calls in {@link #steps}. */
class LoginServiceTest {

    private static final Email EMAIL = new Email("ada@example.de");
    private static final String PASSWORD = "correct horse battery";
    private static final String CLIENT = "192.0.2.1";

    private final List<String> steps = new ArrayList<>();
    private User stored = User.registerCustomer(
            UUID.randomUUID(), EMAIL, new PasswordHash("{test}" + PASSWORD), UUID.randomUUID());
    private boolean customerActive = true;
    private boolean limitReached;
    private boolean inTransaction;

    private final UserRepository users = new UserRepository() {
        @Override
        public void save(User user) {
            throw new AssertionError("a login changes no user");
        }

        @Override
        public boolean saveFirstEmployee(User employee) {
            throw new AssertionError("not needed");
        }

        @Override
        public Optional<User> findById(UUID id) {
            steps.add("find by id");
            return Optional.ofNullable(stored).filter(user -> user.id().equals(id));
        }

        @Override
        public Optional<User> findByEmail(Email email) {
            steps.add("find by email");
            return Optional.ofNullable(stored).filter(user -> user.email().equals(email));
        }
    };

    private final TransactionRunner transactions = new TransactionRunner() {
        @Override
        public <T> T inTransaction(Supplier<T> work) {
            throw new AssertionError("a login changes nothing");
        }

        @Override
        public <T> T inReadOnlyTransaction(Supplier<T> work) {
            inTransaction = true;
            try {
                return work.get();
            } finally {
                inTransaction = false;
            }
        }
    };

    private final PasswordHasher hasher = new PasswordHasher() {
        @Override
        public PasswordHash hash(RawPassword password) {
            return new PasswordHash("{test}" + password.value());
        }

        @Override
        public boolean matches(String password, PasswordHash hash) {
            assertThat(inTransaction).as("slow work inside a transaction").isFalse();
            steps.add("check password");
            return hash.value().equals("{test}" + password);
        }
    };

    private final LoginAttempts attempts = new LoginAttempts() {
        @Override
        public void begin(Email email, String clientAddress) {
            steps.add("begin " + clientAddress);
            if (limitReached) {
                throw new TooManyLoginAttemptsException(Duration.ofMinutes(3));
            }
        }

        @Override
        public void succeeded(Email email, String clientAddress) {
            steps.add("succeeded " + clientAddress);
        }
    };

    private final LoginService service = new LoginService(users,
            new FindActiveUserService(users, customerId -> {
                steps.add("check customer");
                return customerActive;
            }, transactions),
            hasher, userId -> new AccessToken("token of " + userId, Duration.ofMinutes(15)), attempts, transactions);

    @Test
    void correctPasswordGivesATokenForTheUser() {
        AccessToken token = service.login(EMAIL, PASSWORD, CLIENT);

        assertThat(token.value()).isEqualTo("token of " + stored.id());
        assertThat(steps).containsExactly("begin 192.0.2.1", "find by email", "check password", "find by id",
                "check customer", "succeeded 192.0.2.1");
    }

    @Test
    void employeeLogsInWithoutACustomer() {
        stored = User.restore(stored.id(), EMAIL, stored.passwordHash(), Role.EMPLOYEE, null, UserStatus.ACTIVE);

        assertThat(service.login(EMAIL, PASSWORD, CLIENT).value()).isEqualTo("token of " + stored.id());
        assertThat(steps).doesNotContain("check customer");
    }

    @Test
    void wrongPasswordLockedUserAndInactiveCustomerLookTheSame() {
        assertRefused("wrong password");

        customerActive = false;
        assertRefused(PASSWORD);

        customerActive = true;
        stored.lock();
        assertRefused(PASSWORD);
    }

    /** Without this check, a fast answer would show that an address is not registered. */
    @Test
    void aPasswordIsCheckedEvenIfTheUserIsUnknown() {
        stored = null;

        assertRefused(PASSWORD);

        assertThat(steps).containsExactly("begin 192.0.2.1", "find by email", "check password");
    }

    @Test
    void reachedLimitStopsTheLoginBeforeAnyWork() {
        limitReached = true;

        assertThatThrownBy(() -> service.login(EMAIL, PASSWORD, CLIENT))
                .isInstanceOfSatisfying(TooManyLoginAttemptsException.class,
                        e -> assertThat(e.retryAfter()).isEqualTo(Duration.ofMinutes(3)));

        assertThat(steps).containsExactly("begin 192.0.2.1");
    }

    private void assertRefused(String password) {
        assertThatThrownBy(() -> service.login(EMAIL, password, CLIENT))
                .isInstanceOf(LoginFailedException.class)
                .hasMessage("email or password is wrong, or the user may not log in");
        assertThat(steps).doesNotContain("succeeded 192.0.2.1");
    }

    @Test
    void nullIsRejectedAndTheTokenIsHiddenInToString() {
        assertThatNullPointerException().isThrownBy(() -> service.login(null, PASSWORD, CLIENT));
        assertThatNullPointerException().isThrownBy(() -> service.login(EMAIL, null, CLIENT));
        assertThatNullPointerException().isThrownBy(() -> service.login(EMAIL, PASSWORD, null));
        assertThat(service.login(EMAIL, PASSWORD, CLIENT)).hasToString("AccessToken[hidden]");
    }
}
