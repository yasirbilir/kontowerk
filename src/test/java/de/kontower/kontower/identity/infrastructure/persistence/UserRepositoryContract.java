package de.kontower.kontower.identity.infrastructure.persistence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.kontower.kontower.customer.application.CreateCustomerService;
import de.kontower.kontower.identity.application.EmailAlreadyUsedException;
import de.kontower.kontower.identity.application.UserRepository;
import de.kontower.kontower.identity.domain.Email;
import de.kontower.kontower.identity.domain.PasswordHash;
import de.kontower.kontower.identity.domain.Role;
import de.kontower.kontower.identity.domain.User;
import de.kontower.kontower.identity.domain.UserStatus;
import de.kontower.kontower.shared.application.TransactionRunner;
import de.kontower.kontower.support.customer.TestCustomers;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/** What every {@link UserRepository} must do; run against the in-memory and the PostgreSQL implementation. */
abstract class UserRepositoryContract {

    static final PasswordHash HASH = new PasswordHash("{bcrypt}some-hash");

    @Autowired
    UserRepository repository;

    @Autowired
    CreateCustomerService createCustomerService;

    @Autowired
    TransactionRunner transactionRunner;

    static Email newEmail() {
        return new Email(UUID.randomUUID() + "@example.de");
    }

    UUID newCustomer() {
        return TestCustomers.newCustomer(createCustomerService);
    }

    User newUser() {
        return User.registerCustomer(UUID.randomUUID(), newEmail(), HASH, newCustomer());
    }

    static User newEmployee() {
        return User.restore(UUID.randomUUID(), newEmail(), HASH, Role.EMPLOYEE, null, UserStatus.ACTIVE);
    }

    @Test
    void savedUserCanBeReadBack() {
        User user = newUser();
        repository.save(user);

        User loaded = repository.findByEmail(user.email()).orElseThrow();

        assertThat(loaded).isNotSameAs(user).usingRecursiveComparison().isEqualTo(user);
        assertThat(repository.findById(user.id()).orElseThrow())
                .isNotSameAs(user).usingRecursiveComparison().isEqualTo(user);
        assertThat(repository.findByEmail(newEmail())).isEmpty();
        assertThat(repository.findById(UUID.randomUUID())).isEmpty();
    }

    @Test
    void severalEmployeesWithoutCustomerCanBeStored() {
        User first = newEmployee();
        User second = newEmployee();
        repository.save(first);
        repository.save(second);

        assertThat(repository.findByEmail(first.email()).orElseThrow()).usingRecursiveComparison().isEqualTo(first);
        assertThat(repository.findByEmail(second.email()).orElseThrow().customerId()).isEmpty();
    }

    @Test
    void emailCanBeUsedOnlyOnce() {
        User first = newUser();
        repository.save(first);
        Email otherSpelling = new Email(" " + first.email().value().toUpperCase() + " ");
        User second = User.registerCustomer(UUID.randomUUID(), otherSpelling, HASH, newCustomer());

        assertThatThrownBy(() -> repository.save(second)).isInstanceOf(EmailAlreadyUsedException.class);

        assertThat(repository.findByEmail(first.email())).contains(first);
    }

    @Test
    void customerCanHaveOnlyOneUser() {
        User first = newUser();
        repository.save(first);
        User second = User.registerCustomer(UUID.randomUUID(), newEmail(), HASH, first.customerId().orElseThrow());

        assertThatThrownBy(() -> repository.save(second))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("another user already belongs to this customer");

        assertThat(repository.findByEmail(second.email())).isEmpty();
    }

    /** With both conflicts at once, both implementations report the same one. */
    @Test
    void usedEmailIsReportedBeforeTheUsedCustomer() {
        User first = newUser();
        User second = newUser();
        repository.save(first);
        repository.save(second);

        assertThatThrownBy(() -> repository.save(User.registerCustomer(
                UUID.randomUUID(), first.email(), HASH, second.customerId().orElseThrow())))
                .isInstanceOf(EmailAlreadyUsedException.class);
    }

    @Test
    void onlyTheStatusOfAStoredUserChanges() {
        User user = newUser();
        repository.save(user);
        User changed = User.restore(user.id(), user.email(), new PasswordHash("{bcrypt}other"), Role.EMPLOYEE, null,
                UserStatus.LOCKED);

        repository.save(changed);

        User loaded = repository.findByEmail(user.email()).orElseThrow();
        assertThat(loaded.status()).isEqualTo(UserStatus.LOCKED);
        assertThat(loaded.passwordHash()).isEqualTo(HASH);
        assertThat(loaded.role()).isEqualTo(Role.CUSTOMER);
        assertThat(loaded.customerId()).isEqualTo(user.customerId());
    }

    @Test
    void emailOfAStoredUserCannotChange() {
        User user = newUser();
        repository.save(user);
        User changed = User.registerCustomer(user.id(), newEmail(), HASH, user.customerId().orElseThrow());

        assertThatThrownBy(() -> repository.save(changed))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("different email address");
    }

    @Test
    void changesWithoutSaveAreNotStored() {
        User user = newUser();
        repository.save(user);
        user.lock();
        repository.findByEmail(user.email()).orElseThrow().lock();

        assertThat(repository.findByEmail(user.email()).orElseThrow().status()).isEqualTo(UserStatus.ACTIVE);
    }

    @Test
    void newUserAndChangedStatusAreRolledBack() {
        User existing = newUser();
        repository.save(existing);
        User added = newUser();

        assertThatThrownBy(() -> transactionRunner.inTransaction(() -> {
            repository.save(added);
            existing.lock();
            repository.save(existing);
            throw new IllegalStateException("later step failed");
        })).hasMessage("later step failed");

        assertThat(repository.findByEmail(added.email())).isEmpty();
        assertThat(repository.findByEmail(existing.email()).orElseThrow().status()).isEqualTo(UserStatus.ACTIVE);
    }
}
