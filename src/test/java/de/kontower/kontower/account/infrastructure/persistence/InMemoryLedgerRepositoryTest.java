package de.kontower.kontower.account.infrastructure.persistence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.kontower.kontower.account.domain.Deposit;
import de.kontower.kontower.account.domain.Iban;
import de.kontower.kontower.account.domain.LedgerTransaction;
import de.kontower.kontower.account.domain.Money;
import de.kontower.kontower.account.domain.Transfer;
import de.kontower.kontower.shared.persistence.DirectTransactionRunner;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.Currency;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class InMemoryLedgerRepositoryTest {

    private static final UUID USER_ID = UUID.randomUUID();
    private static final Money TEN = Money.of(BigDecimal.TEN, Currency.getInstance("EUR"));

    private final InMemoryLedgerRepository repository = new InMemoryLedgerRepository();
    private final Deposit deposit = deposit(UUID.randomUUID());
    private final Transfer transfer = transfer(UUID.randomUUID());

    private static Deposit deposit(UUID id) {
        return new Deposit(id, UUID.randomUUID(), TEN, TEN, Instant.now(), UUID.randomUUID());
    }

    private static Transfer transfer(UUID id) {
        return new Transfer(id, UUID.randomUUID(), Iban.of("DE66100200300010000001"),
                UUID.randomUUID(), Iban.of("DE39100200300010000002"), TEN, Instant.now(), UUID.randomUUID());
    }

    private static LedgerTransaction posted(Deposit deposit) {
        return LedgerTransaction.deposit(UUID.randomUUID(), deposit, USER_ID);
    }

    private static LedgerTransaction posted(Transfer transfer) {
        return LedgerTransaction.transfer(UUID.randomUUID(), transfer, USER_ID);
    }

    private static LedgerTransaction openingBalance(UUID id) {
        return LedgerTransaction.openingBalance(id, UUID.randomUUID(), TEN, Instant.now());
    }

    @Test
    void findsSavedTransactionsOfEveryType() {
        LedgerTransaction ofDeposit = posted(deposit);
        LedgerTransaction ofTransfer = posted(transfer);
        LedgerTransaction opening = openingBalance(UUID.randomUUID());

        repository.save(ofDeposit);
        repository.save(ofTransfer);
        repository.save(opening);

        assertThat(repository.findById(ofDeposit.id())).contains(ofDeposit);
        assertThat(repository.findById(ofTransfer.id())).contains(ofTransfer);
        assertThat(repository.findById(opening.id())).contains(opening);
        assertThat(repository.findById(UUID.randomUUID())).isEmpty();
    }

    @Test
    void depositCanBePostedOnlyOnce() {
        LedgerTransaction first = posted(deposit);
        LedgerTransaction second = posted(deposit);
        repository.save(first);

        assertThatThrownBy(() -> repository.save(second))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("already posted");

        assertThat(repository.findById(first.id())).contains(first);
        assertThat(repository.findById(second.id())).isEmpty();
    }

    @Test
    void transferCanBePostedOnlyOnce() {
        LedgerTransaction second = posted(transfer);
        repository.save(posted(transfer));

        assertThatThrownBy(() -> repository.save(second))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("already posted");

        assertThat(repository.findById(second.id())).isEmpty();
    }

    /** As in PostgreSQL, where the two ids have separate unique constraints. */
    @Test
    void transferAndDepositWithTheSameIdAreDifferent() {
        UUID sharedId = UUID.randomUUID();
        LedgerTransaction ofDeposit = posted(deposit(sharedId));
        LedgerTransaction ofTransfer = posted(transfer(sharedId));

        repository.save(ofDeposit);
        repository.save(ofTransfer);

        assertThat(repository.findById(ofTransfer.id())).contains(ofTransfer);
    }

    @Test
    void usedIdIsRejectedAndKeepsTheFirstTransaction() {
        LedgerTransaction first = openingBalance(UUID.randomUUID());
        repository.save(first);

        assertThatThrownBy(() -> repository.save(openingBalance(first.id())))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("already stored");

        assertThat(repository.findById(first.id())).contains(first);
    }

    @Test
    void failedTransactionIsRolledBackAndTheSameDepositCanBePostedAgain() {
        LedgerTransaction existing = posted(transfer);
        LedgerTransaction rolledBack = posted(deposit);
        repository.save(existing);

        assertThatThrownBy(() -> new DirectTransactionRunner(repository).inTransaction(() -> {
            repository.save(rolledBack);
            throw new IllegalStateException("later step failed");
        })).hasMessage("later step failed");

        assertThat(repository.findById(rolledBack.id())).isEmpty();
        assertThat(repository.findById(existing.id())).contains(existing);
        assertThatThrownBy(() -> repository.save(posted(transfer))).hasMessageContaining("already posted");
        repository.save(rolledBack);
        assertThat(repository.findById(rolledBack.id())).contains(rolledBack);
    }

    @Test
    void rejectsNullArguments() {
        assertThatThrownBy(() -> repository.save(null)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> repository.findById(null)).isInstanceOf(NullPointerException.class);
    }
}
