package de.kontower.kontower.account.infrastructure.persistence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.kontower.kontower.account.application.ConcurrencyConflictException;
import de.kontower.kontower.account.domain.Iban;
import de.kontower.kontower.account.domain.Money;
import de.kontower.kontower.account.domain.Transfer;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.Currency;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class InMemoryTransferRepositoryTest {

    private static final UUID SOURCE_ID = UUID.randomUUID();
    private static final UUID KEY = UUID.randomUUID();

    private final InMemoryTransferRepository repository = new InMemoryTransferRepository();

    private static Transfer transfer(UUID sourceId, UUID key) {
        return new Transfer(UUID.randomUUID(), sourceId, Iban.of("DE66100200300010000001"),
                UUID.randomUUID(), Iban.of("DE39100200300010000002"),
                Money.of(BigDecimal.TEN, Currency.getInstance("EUR")), Instant.now(), key);
    }

    @Test
    void findsASavedTransferByItsIdempotencyKey() {
        Transfer transfer = transfer(SOURCE_ID, KEY);
        repository.save(transfer);

        assertThat(repository.findByIdempotencyKey(SOURCE_ID, KEY)).contains(transfer);
    }

    @Test
    void returnsEmptyForAnotherKeyOrAnotherSourceAccount() {
        repository.save(transfer(SOURCE_ID, KEY));

        assertThat(repository.findByIdempotencyKey(SOURCE_ID, UUID.randomUUID())).isEmpty();
        assertThat(repository.findByIdempotencyKey(UUID.randomUUID(), KEY)).isEmpty();
    }

    @Test
    void usedKeyOfTheSameSourceAccountIsAConflictAndKeepsTheFirstTransfer() {
        Transfer first = transfer(SOURCE_ID, KEY);
        repository.save(first);

        assertThatThrownBy(() -> repository.save(transfer(SOURCE_ID, KEY)))
                .isInstanceOf(ConcurrencyConflictException.class);

        assertThat(repository.findByIdempotencyKey(SOURCE_ID, KEY)).contains(first);
    }

    @Test
    void differentSourceAccountsCanUseTheSameKey() {
        Transfer first = transfer(SOURCE_ID, KEY);
        Transfer second = transfer(UUID.randomUUID(), KEY);

        repository.save(first);
        repository.save(second);

        assertThat(repository.findByIdempotencyKey(SOURCE_ID, KEY)).contains(first);
        assertThat(repository.findByIdempotencyKey(second.sourceAccountId(), KEY)).contains(second);
    }

    @Test
    void historyContainsOutgoingAndIncomingTransfersNewestFirst() {
        Instant start = Instant.parse("2026-12-27T10:00:00Z");
        UUID other = UUID.randomUUID();
        Transfer oldest = transfer(SOURCE_ID, other, start);
        Transfer middle = transfer(other, SOURCE_ID, start.plusSeconds(1));
        Transfer newest = transfer(SOURCE_ID, other, start.plusSeconds(2));
        repository.save(middle);
        repository.save(newest);
        repository.save(oldest);
        repository.save(transfer(other, UUID.randomUUID(), start.plusSeconds(3)));

        assertThat(repository.findByAccountId(SOURCE_ID, 0, 20)).containsExactly(newest, middle, oldest);
        assertThat(repository.findByAccountId(SOURCE_ID, 0, 2)).containsExactly(newest, middle);
        assertThat(repository.findByAccountId(SOURCE_ID, 1, 2)).containsExactly(oldest);
        assertThat(repository.findByAccountId(SOURCE_ID, 1_000_000, 100)).isEmpty();
        assertThat(repository.findByAccountId(UUID.randomUUID(), 0, 20)).isEmpty();
    }

    private static Transfer transfer(UUID sourceId, UUID targetId, Instant executedAt) {
        return new Transfer(UUID.randomUUID(), sourceId, Iban.of("DE66100200300010000001"),
                targetId, Iban.of("DE39100200300010000002"),
                Money.of(BigDecimal.TEN, Currency.getInstance("EUR")), executedAt, UUID.randomUUID());
    }

    @Test
    void restoringASnapshotRemovesLaterTransfers() {
        Transfer existing = transfer(SOURCE_ID, KEY);
        repository.save(existing);
        Runnable restore = repository.snapshot();
        Transfer later = transfer(SOURCE_ID, UUID.randomUUID());
        repository.save(later);

        restore.run();

        assertThat(repository.findByIdempotencyKey(SOURCE_ID, KEY)).contains(existing);
        assertThat(repository.findByIdempotencyKey(SOURCE_ID, later.idempotencyKey())).isEmpty();
    }

    @Test
    void rejectsNullArguments() {
        assertThatThrownBy(() -> repository.save(null)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> repository.findByAccountId(null, 0, 20)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> repository.findByIdempotencyKey(null, KEY)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> repository.findByIdempotencyKey(SOURCE_ID, null))
                .isInstanceOf(NullPointerException.class);
    }
}
