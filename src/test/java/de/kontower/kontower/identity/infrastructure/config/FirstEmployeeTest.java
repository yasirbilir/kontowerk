package de.kontower.kontower.identity.infrastructure.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.kontower.kontower.identity.application.CreateFirstEmployeeService;
import de.kontower.kontower.identity.application.EmailAlreadyUsedException;
import de.kontower.kontower.identity.domain.Email;
import de.kontower.kontower.identity.domain.InvalidRegistrationDataException;
import de.kontower.kontower.identity.domain.PasswordHash;
import de.kontower.kontower.identity.domain.Role;
import de.kontower.kontower.identity.domain.User;
import de.kontower.kontower.identity.infrastructure.persistence.InMemoryUserRepository;
import de.kontower.kontower.identity.infrastructure.security.DelegatingPasswordHasher;
import de.kontower.kontower.shared.persistence.DirectTransactionRunner;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

/** {@link FirstEmployeeInitializer} and {@link CreateFirstEmployeeService} with the in-memory repository. */
@ExtendWith(OutputCaptureExtension.class)
class FirstEmployeeTest {

    private static final String EMAIL = "boss@example.de";
    private static final String PASSWORD = "correct horse battery";

    private final InMemoryUserRepository users = new InMemoryUserRepository();
    private final DelegatingPasswordHasher hasher = new DelegatingPasswordHasher();

    private void start(String email, String password) {
        new FirstEmployeeInitializer(
                new CreateFirstEmployeeService(users, hasher, new DirectTransactionRunner(users)), email, password)
                .afterSingletonsInstantiated();
    }

    @Test
    void createsAnEmployeeWithThePasswordAndLogsNoValues(CapturedOutput output) {
        start(EMAIL, PASSWORD);

        User employee = users.findByEmail(new Email(EMAIL)).orElseThrow();
        assertThat(employee.role()).isEqualTo(Role.EMPLOYEE);
        assertThat(hasher.matches(PASSWORD, employee.passwordHash())).isTrue();
        assertThat(output.getAll()).contains("The first employee was created.").doesNotContain(EMAIL, PASSWORD);
    }

    @Test
    void secondStartChangesNothing(CapturedOutput output) {
        start(EMAIL, PASSWORD);
        start(EMAIL, "another password");
        start("second@example.de", PASSWORD);

        assertThat(hasher.matches(PASSWORD, users.findByEmail(new Email(EMAIL)).orElseThrow().passwordHash())).isTrue();
        assertThat(users.findByEmail(new Email("second@example.de"))).isEmpty();
        assertThat(output.getAll()).contains("An employee already exists, nothing was changed.");
    }

    /** Otherwise locking the only employee would open the way for a new one. */
    @Test
    void lockedEmployeeCountsToo() {
        start(EMAIL, PASSWORD);
        User employee = users.findByEmail(new Email(EMAIL)).orElseThrow();
        employee.lock();
        users.save(employee);

        start("second@example.de", PASSWORD);

        assertThat(users.findByEmail(new Email("second@example.de"))).isEmpty();
    }

    @Test
    void withoutSettingsNothingHappens(CapturedOutput output) {
        start("", "");

        assertThat(output.getAll()).doesNotContain("employee");
    }

    @Test
    void incompleteOrInvalidSettingsStopTheStart() {
        for (String[] incomplete : new String[][] {{EMAIL, ""}, {"", PASSWORD}}) {
            assertThatThrownBy(() -> start(incomplete[0], incomplete[1]))
                    .isInstanceOf(IllegalStateException.class).hasMessageContaining("must be set together")
                    .hasMessageNotContainingAny(EMAIL, PASSWORD);
        }
        assertThatThrownBy(() -> start(EMAIL, "too short")).isInstanceOf(InvalidRegistrationDataException.class)
                .hasMessageNotContaining("too short");
        assertThatThrownBy(() -> start("boss", PASSWORD)).isInstanceOf(InvalidRegistrationDataException.class);
    }

    /** A customer must not silently become an employee. */
    @Test
    void addressOfACustomerStopsTheStart() {
        users.save(User.registerCustomer(
                UUID.randomUUID(), new Email(EMAIL), new PasswordHash("{x}y"), UUID.randomUUID()));

        assertThatThrownBy(() -> start(EMAIL, PASSWORD)).isInstanceOf(EmailAlreadyUsedException.class);
    }
}
