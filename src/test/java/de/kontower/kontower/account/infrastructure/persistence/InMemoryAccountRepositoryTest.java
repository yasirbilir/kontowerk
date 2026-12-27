package de.kontower.kontower.account.infrastructure.persistence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.kontower.kontower.account.domain.Account;
import de.kontower.kontower.account.domain.AccountStatus;
import de.kontower.kontower.account.domain.Iban;
import de.kontower.kontower.account.domain.Money;
import java.math.BigDecimal;
import java.util.Currency;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class InMemoryAccountRepositoryTest {

    /** Public documentation example IBANs, not real personal accounts. */
    private static final Iban IBAN_A = Iban.of("DE89370400440532013000");
    private static final Iban IBAN_B = Iban.of("DE68210501700012345678");

    private final InMemoryAccountRepository repository = new InMemoryAccountRepository();

    private static Account account(UUID id, Iban iban, String balance) {
        return new Account(id, UUID.randomUUID(), iban,
                eur(balance), AccountStatus.ACTIVE);
    }

    private static Money eur(String amount) {
        return Money.of(new BigDecimal(amount), Currency.getInstance("EUR"));
    }

    /** Compares every field, because {@code Account.equals} only compares the id. */
    private void assertStored(Account expected) {
        assertThat(repository.findById(expected.id())).get().usingRecursiveComparison().isEqualTo(expected);
    }

    @Test
    void savesAccount() {
        Account account = account(UUID.randomUUID(), IBAN_A, "0.00");

        repository.save(account);

        assertStored(account);
        assertThat(repository.count()).isEqualTo(1);
    }

    @Test
    void reportsIbanOfSavedAccountAsExisting() {
        repository.save(account(UUID.randomUUID(), IBAN_A, "0.00"));

        assertThat(repository.existsByIban(IBAN_A)).isTrue();
    }

    @Test
    void reportsUnknownIbanAsNotExisting() {
        repository.save(account(UUID.randomUUID(), IBAN_A, "0.00"));

        assertThat(repository.existsByIban(IBAN_B)).isFalse();
    }

    @Test
    void emptyRepositoryContainsNoIban() {
        assertThat(repository.existsByIban(IBAN_A)).isFalse();
        assertThat(repository.count()).isZero();
    }

    @Test
    void savingSameAccountTwiceKeepsSingleEntry() {
        Account account = account(UUID.randomUUID(), IBAN_A, "0.00");

        repository.save(account);
        repository.save(account);

        assertThat(repository.count()).isEqualTo(1);
    }

    @Test
    void savingAccountWithExistingIdReplacesStoredState() {
        UUID id = UUID.randomUUID();
        Account original = account(id, IBAN_A, "0.00");
        Account updated = account(id, IBAN_A, "50.00");

        repository.save(original);
        repository.save(updated);

        assertThat(repository.count()).isEqualTo(1);
        assertStored(updated);
    }

    @Test
    void rejectsDifferentAccountWithAlreadyAssignedIban() {
        repository.save(account(UUID.randomUUID(), IBAN_A, "0.00"));
        Account other = account(UUID.randomUUID(), IBAN_A, "0.00");

        assertThatThrownBy(() -> repository.save(other))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("already assigned");
        assertThat(repository.count()).isEqualTo(1);
        assertThat(repository.findById(other.id())).isEmpty();
    }

    @Test
    void rejectsExistingIdWithDifferentIban() {
        UUID id = UUID.randomUUID();
        repository.save(account(id, IBAN_A, "0.00"));

        assertThatThrownBy(() -> repository.save(account(id, IBAN_B, "0.00")))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("different IBAN");
        assertThat(repository.existsByIban(IBAN_B)).isFalse();
        assertThat(repository.count()).isEqualTo(1);
    }

    @Test
    void findsSavedAccountById() {
        Account account = account(UUID.randomUUID(), IBAN_A, "0.00");
        repository.save(account);

        assertStored(account);
    }

    // --- findByIban ---

    @Test
    void findsTheAccountWithTheGivenIban() {
        Account account = account(UUID.randomUUID(), IBAN_A, "10.00");
        repository.save(account);
        repository.save(account(UUID.randomUUID(), IBAN_B, "20.00"));

        assertThat(repository.findByIban(IBAN_A)).get().usingRecursiveComparison().isEqualTo(account);
    }

    @Test
    void returnsEmptyForUnknownIban() {
        repository.save(account(UUID.randomUUID(), IBAN_A, "0.00"));

        assertThat(repository.findByIban(IBAN_B)).isEmpty();
    }

    @Test
    void changingAnAccountFoundByIbanDoesNotChangeTheStoredOne() {
        repository.save(account(UUID.randomUUID(), IBAN_A, "0.00"));

        repository.findByIban(IBAN_A).orElseThrow().deposit(eur("50.00"));

        assertThat(repository.findByIban(IBAN_A).orElseThrow().balance()).isEqualTo(eur("0.00"));
    }

    // --- copies: only save() changes the stored state, as with a database ---

    @Test
    void changingAFoundAccountDoesNotChangeTheStoredOne() {
        Account account = account(UUID.randomUUID(), IBAN_A, "0.00");
        repository.save(account);

        Account found = repository.findById(account.id()).orElseThrow();
        found.deposit(eur("50.00"));
        found.freeze();

        Account stored = repository.findById(account.id()).orElseThrow();
        assertThat(stored.balance()).isEqualTo(eur("0.00"));
        assertThat(stored.status()).isEqualTo(AccountStatus.ACTIVE);
    }

    @Test
    void changingAnAccountAfterSavingDoesNotChangeTheStoredOne() {
        Account account = account(UUID.randomUUID(), IBAN_A, "0.00");
        repository.save(account);

        account.deposit(eur("50.00"));

        assertThat(repository.findById(account.id()).orElseThrow().balance()).isEqualTo(eur("0.00"));
    }

    // --- snapshot ---

    @Test
    void restoringASnapshotUndoesUpdatesAndNewAccounts() {
        Account existing = account(UUID.randomUUID(), IBAN_A, "10.00");
        repository.save(existing);
        Runnable restore = repository.snapshot();

        Account changed = repository.findById(existing.id()).orElseThrow();
        changed.deposit(eur("50.00"));
        repository.save(changed);
        Account added = account(UUID.randomUUID(), IBAN_B, "0.00");
        repository.save(added);
        restore.run();

        assertStored(existing);
        assertThat(repository.count()).isEqualTo(1);
        assertThat(repository.findById(added.id())).isEmpty();
        assertThat(repository.existsByIban(IBAN_A)).isTrue();
        assertThat(repository.existsByIban(IBAN_B)).isFalse();
    }

    @Test
    void returnsEmptyForUnknownId() {
        repository.save(account(UUID.randomUUID(), IBAN_A, "0.00"));

        assertThat(repository.findById(UUID.randomUUID())).isEmpty();
    }

    @Test
    void rejectsNullArguments() {
        assertThatThrownBy(() -> repository.save(null)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> repository.existsByIban(null)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> repository.findById(null)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> repository.findByIban(null)).isInstanceOf(NullPointerException.class);
    }
}
