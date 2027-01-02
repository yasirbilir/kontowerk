package de.kontower.kontower.account.infrastructure.persistence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.kontower.kontower.account.domain.Deposit;
import de.kontower.kontower.account.domain.Money;
import de.kontower.kontower.shared.application.ConcurrencyConflictException;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.Currency;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class InMemoryDepositRepositoryTest {

    private static final UUID ACCOUNT_ID = UUID.randomUUID();
    private static final UUID KEY = UUID.randomUUID();

    private final InMemoryDepositRepository repository = new InMemoryDepositRepository();

    private static Deposit deposit(UUID accountId, UUID key) {
        Money ten = Money.of(BigDecimal.TEN, Currency.getInstance("EUR"));
        return new Deposit(UUID.randomUUID(), accountId, ten, ten, Instant.now(), key);
    }

    @Test
    void findsADepositOnlyByItsAccountAndKey() {
        Deposit deposit = deposit(ACCOUNT_ID, KEY);
        repository.save(deposit);

        assertThat(repository.findByIdempotencyKey(ACCOUNT_ID, KEY)).contains(deposit);
        assertThat(repository.findByIdempotencyKey(ACCOUNT_ID, UUID.randomUUID())).isEmpty();
        assertThat(repository.findByIdempotencyKey(UUID.randomUUID(), KEY)).isEmpty();
    }

    @Test
    void usedKeyOfTheSameAccountIsAConflictAndKeepsTheFirstDeposit() {
        Deposit first = deposit(ACCOUNT_ID, KEY);
        repository.save(first);

        assertThatThrownBy(() -> repository.save(deposit(ACCOUNT_ID, KEY)))
                .isInstanceOf(ConcurrencyConflictException.class);

        assertThat(repository.findByIdempotencyKey(ACCOUNT_ID, KEY)).contains(first);
    }

    @Test
    void differentAccountsCanUseTheSameKey() {
        Deposit first = deposit(ACCOUNT_ID, KEY);
        Deposit second = deposit(UUID.randomUUID(), KEY);

        repository.save(first);
        repository.save(second);

        assertThat(repository.findByIdempotencyKey(ACCOUNT_ID, KEY)).contains(first);
        assertThat(repository.findByIdempotencyKey(second.accountId(), KEY)).contains(second);
    }

    @Test
    void restoringASnapshotRemovesLaterDeposits() {
        Deposit existing = deposit(ACCOUNT_ID, KEY);
        repository.save(existing);
        Runnable restore = repository.snapshot();
        Deposit later = deposit(ACCOUNT_ID, UUID.randomUUID());
        repository.save(later);

        restore.run();

        assertThat(repository.findByIdempotencyKey(ACCOUNT_ID, KEY)).contains(existing);
        assertThat(repository.findByIdempotencyKey(ACCOUNT_ID, later.idempotencyKey())).isEmpty();
    }

    @Test
    void rejectsNullArguments() {
        assertThatThrownBy(() -> repository.save(null)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> repository.findByIdempotencyKey(null, KEY)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> repository.findByIdempotencyKey(ACCOUNT_ID, null))
                .isInstanceOf(NullPointerException.class);
    }
}
