package de.kontower.kontower.identity.infrastructure.config;

import de.kontower.kontower.identity.application.CreateFirstEmployeeService;
import de.kontower.kontower.identity.domain.Email;
import de.kontower.kontower.identity.domain.RawPassword;
import java.util.Objects;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.SmartInitializingSingleton;

/**
 * Creates the first employee from two settings when the application starts, before it accepts requests.
 * Without them it does nothing. If only one is set, or a value is invalid, the application does not
 * start, because a silently missing employee would be noticed much later.
 * <p>
 * There is no endpoint for this: the first person to find it would become an employee. There is no
 * migration either: it would store the credentials in the repository.
 */
class FirstEmployeeInitializer implements SmartInitializingSingleton {

    private static final Logger log = LoggerFactory.getLogger(FirstEmployeeInitializer.class);

    private final CreateFirstEmployeeService createFirstEmployeeService;
    private final String email;
    private final String password;

    /** @param email and {@code password}: empty if not set */
    FirstEmployeeInitializer(CreateFirstEmployeeService createFirstEmployeeService, String email, String password) {
        this.createFirstEmployeeService =
                Objects.requireNonNull(createFirstEmployeeService, "createFirstEmployeeService must not be null");
        this.email = Objects.requireNonNull(email, "email must not be null");
        this.password = Objects.requireNonNull(password, "password must not be null");
    }

    @Override
    public void afterSingletonsInstantiated() {
        if (email.isEmpty() && password.isEmpty()) {
            return;
        }
        if (email.isEmpty() || password.isEmpty()) {
            throw new IllegalStateException(
                    "KONTOWER_FIRST_EMPLOYEE_EMAIL and KONTOWER_FIRST_EMPLOYEE_PASSWORD must be set together");
        }
        boolean created = createFirstEmployeeService.createFirstEmployee(new Email(email), new RawPassword(password));
        log.warn("{} Remove KONTOWER_FIRST_EMPLOYEE_EMAIL and KONTOWER_FIRST_EMPLOYEE_PASSWORD from the environment.",
                created ? "The first employee was created." : "An employee already exists, nothing was changed.");
    }
}
