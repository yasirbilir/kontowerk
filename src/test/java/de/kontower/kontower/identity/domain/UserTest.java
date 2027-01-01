package de.kontower.kontower.identity.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

import java.util.UUID;
import org.junit.jupiter.api.Test;

class UserTest {

    private static final UUID ID = UUID.randomUUID();
    private static final UUID CUSTOMER_ID = UUID.randomUUID();
    private static final Email EMAIL = new Email("ada@example.de");
    private static final PasswordHash HASH = new PasswordHash("{bcrypt}secret-hash");

    @Test
    void registeredCustomerIsAnActiveUserWithTheRoleCustomer() {
        User user = User.registerCustomer(ID, EMAIL, HASH, CUSTOMER_ID);

        assertThat(user.id()).isEqualTo(ID);
        assertThat(user.email()).isEqualTo(EMAIL);
        assertThat(user.passwordHash()).isEqualTo(HASH);
        assertThat(user.role()).isEqualTo(Role.CUSTOMER);
        assertThat(user.status()).isEqualTo(UserStatus.ACTIVE);
        assertThat(user.customerId()).contains(CUSTOMER_ID);
    }

    @Test
    void customerUserNeedsACustomer() {
        assertThatIllegalArgumentException().isThrownBy(() -> User.registerCustomer(ID, EMAIL, HASH, null))
                .withMessage("a CUSTOMER user must belong to a customer");
        assertThatIllegalArgumentException().isThrownBy(
                () -> User.restore(ID, EMAIL, HASH, Role.CUSTOMER, null, UserStatus.ACTIVE));
    }

    @Test
    void employeeMustNotHaveACustomer() {
        User employee = User.restore(ID, EMAIL, HASH, Role.EMPLOYEE, null, UserStatus.LOCKED);
        assertThat(employee.customerId()).isEmpty();
        assertThat(employee.status()).isEqualTo(UserStatus.LOCKED);

        assertThatIllegalArgumentException().isThrownBy(
                        () -> User.restore(ID, EMAIL, HASH, Role.EMPLOYEE, CUSTOMER_ID, UserStatus.ACTIVE))
                .withMessage("an EMPLOYEE user must not belong to a customer");
    }

    @Test
    void createdEmployeeIsActiveAndHasNoCustomer() {
        User employee = User.createEmployee(ID, EMAIL, HASH);

        assertThat(employee.role()).isEqualTo(Role.EMPLOYEE);
        assertThat(employee.status()).isEqualTo(UserStatus.ACTIVE);
        assertThat(employee.customerId()).isEmpty();
    }

    @Test
    void userCanBeLockedAndUnlocked() {
        User user = User.registerCustomer(ID, EMAIL, HASH, CUSTOMER_ID);
        user.lock();
        user.lock();
        assertThat(user.status()).isEqualTo(UserStatus.LOCKED);
        user.unlock();
        user.unlock();
        assertThat(user.status()).isEqualTo(UserStatus.ACTIVE);
    }

    @Test
    void nullValuesAreRejected() {
        UserStatus active = UserStatus.ACTIVE;
        assertThatNullPointerException().isThrownBy(() -> User.registerCustomer(null, EMAIL, HASH, CUSTOMER_ID));
        assertThatNullPointerException().isThrownBy(() -> User.registerCustomer(ID, null, HASH, CUSTOMER_ID));
        assertThatNullPointerException().isThrownBy(() -> User.registerCustomer(ID, EMAIL, null, CUSTOMER_ID));
        assertThatNullPointerException().isThrownBy(() -> User.restore(ID, EMAIL, HASH, null, null, active));
        assertThatNullPointerException().isThrownBy(
                () -> User.restore(ID, EMAIL, HASH, Role.EMPLOYEE, null, null));
    }

    @Test
    void identityIsTheIdAndToStringContainsNoSensitiveData() {
        User user = User.registerCustomer(ID, EMAIL, HASH, CUSTOMER_ID);
        User sameId = User.restore(ID, new Email("x@example.de"), HASH, Role.EMPLOYEE, null, UserStatus.LOCKED);

        assertThat(user).isEqualTo(sameId).hasSameHashCodeAs(sameId);
        assertThat(user).isNotEqualTo(User.registerCustomer(UUID.randomUUID(), EMAIL, HASH, CUSTOMER_ID));
        assertThat(user).hasToString("User[id=" + ID + ", role=CUSTOMER, status=ACTIVE]");
    }
}
