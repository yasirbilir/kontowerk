package de.kontower.kontower.identity.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.kontower.kontower.identity.domain.Email;
import de.kontower.kontower.identity.domain.InvalidRegistrationDataException;
import de.kontower.kontower.identity.domain.PasswordHash;
import de.kontower.kontower.identity.domain.RawPassword;
import de.kontower.kontower.identity.domain.Role;
import de.kontower.kontower.identity.domain.User;
import de.kontower.kontower.identity.domain.UserStatus;
import de.kontower.kontower.shared.application.TransactionRunner;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;
import org.junit.jupiter.api.Test;

/** Unit test: every port writes what it is asked to do into {@link #steps}. */
class RegisterCustomerUserServiceTest {

    private static final Email EMAIL = new Email("ada@example.de");
    private static final RawPassword PASSWORD = new RawPassword("correct horse battery");
    private static final LocalDate BORN = LocalDate.of(1990, 5, 17);
    private static final UUID CUSTOMER_ID = UUID.randomUUID();

    private final List<String> steps = new ArrayList<>();
    private User stored;
    private boolean emailUsed;

    private final UserRepository users = new UserRepository() {
        @Override
        public void save(User user) {
            steps.add("save user");
            stored = user;
        }

        @Override
        public boolean saveFirstEmployee(User employee) {
            throw new AssertionError("not needed");
        }

        @Override
        public Optional<User> findById(UUID id) {
            throw new AssertionError("not needed");
        }

        @Override
        public Optional<User> findByEmail(Email email) {
            steps.add("find " + email.value());
            return emailUsed
                    ? Optional.of(User.registerCustomer(UUID.randomUUID(), email, new PasswordHash("{x}y"), CUSTOMER_ID))
                    : Optional.empty();
        }
    };

    private final TransactionRunner transactions = new TransactionRunner() {
        @Override
        public <T> T inTransaction(Supplier<T> work) {
            steps.add("begin");
            T result = work.get();
            steps.add("commit");
            return result;
        }

        @Override
        public <T> T inReadOnlyTransaction(Supplier<T> work) {
            throw new AssertionError("a registration needs a read-write transaction");
        }
    };

    private CustomerRegistration customers = (firstName, lastName, dateOfBirth) -> {
        steps.add("create customer " + firstName + " " + lastName + " " + dateOfBirth);
        return CUSTOMER_ID;
    };

    private final PasswordHasher hasher = new PasswordHasher() {
        @Override
        public PasswordHash hash(RawPassword password) {
            steps.add("hash");
            return new PasswordHash("{test}" + password.value().hashCode());
        }

        @Override
        public boolean matches(String password, PasswordHash hash) {
            throw new AssertionError("a registration checks no password");
        }
    };

    private User register() {
        return new RegisterCustomerUserService(users, customers, hasher, transactions)
                .register(EMAIL, PASSWORD, "Ada", "Lovelace", BORN);
    }

    @Test
    void hashesBeforeTheOneTransactionThatCreatesCustomerAndUser() {
        User user = register();

        assertThat(steps).containsExactly("hash", "begin", "find ada@example.de",
                "create customer Ada Lovelace 1990-05-17", "save user", "commit");
        assertThat(user).isSameAs(stored);
        assertThat(user.email()).isEqualTo(EMAIL);
        assertThat(user.role()).isEqualTo(Role.CUSTOMER);
        assertThat(user.status()).isEqualTo(UserStatus.ACTIVE);
        assertThat(user.customerId()).contains(CUSTOMER_ID);
    }

    @Test
    void onlyTheHashReachesTheRepository() {
        register();

        assertThat(stored.passwordHash()).isEqualTo(new PasswordHash("{test}" + PASSWORD.value().hashCode()));
        assertThat(stored.passwordHash().value()).doesNotContain(PASSWORD.value());
    }

    @Test
    void usedEmailCreatesNothing() {
        emailUsed = true;

        assertThatThrownBy(this::register)
                .isInstanceOf(EmailAlreadyUsedException.class)
                .hasMessage("the email address is already used");

        assertThat(steps).containsExactly("hash", "begin", "find ada@example.de");
    }

    @Test
    void rejectedCustomerDataCreatesNoUser() {
        customers = (firstName, lastName, dateOfBirth) -> {
            throw new InvalidRegistrationDataException("dateOfBirth must not be in the future");
        };

        assertThatThrownBy(this::register).isInstanceOf(InvalidRegistrationDataException.class);

        assertThat(stored).isNull();
        assertThat(steps).doesNotContain("commit");
    }

    @Test
    void nullArgumentsAreRejectedBeforeAnyWork() {
        RegisterCustomerUserService service = new RegisterCustomerUserService(users, customers, hasher, transactions);

        assertThatNullPointerException().isThrownBy(() -> service.register(null, PASSWORD, "Ada", "L", BORN));
        assertThatNullPointerException().isThrownBy(() -> service.register(EMAIL, null, "Ada", "L", BORN));
        assertThatNullPointerException().isThrownBy(() -> service.register(EMAIL, PASSWORD, null, "L", BORN));
        assertThatNullPointerException().isThrownBy(() -> service.register(EMAIL, PASSWORD, "Ada", null, BORN));
        assertThatNullPointerException().isThrownBy(() -> service.register(EMAIL, PASSWORD, "Ada", "L", null));
        assertThat(steps).isEmpty();
    }
}
