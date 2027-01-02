package de.kontower.kontower.account.infrastructure.persistence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.kontower.kontower.account.application.OpenAccountService;
import de.kontower.kontower.account.application.TransferRepository;
import de.kontower.kontower.account.domain.Account;
import de.kontower.kontower.account.domain.Money;
import de.kontower.kontower.account.domain.Transfer;
import de.kontower.kontower.customer.application.CreateCustomerService;
import de.kontower.kontower.shared.application.ConcurrencyConflictException;
import de.kontower.kontower.shared.application.TransactionRunner;
import de.kontower.kontower.support.customer.TestCustomers;
import de.kontower.kontower.support.identity.TestCallers;
import de.kontower.kontower.support.postgres.PostgresIntegrationTest;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Currency;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.simple.JdbcClient;

/**
 * {@link JpaTransferRepositoryAdapter} and the constraints of the {@code transfer} table against
 * PostgreSQL in Docker. The database is shared, so every test opens its own accounts.
 */
@PostgresIntegrationTest
class JpaTransferRepositoryAdapterPostgresTest {

    @Autowired
    private TransferRepository repository;

    @Autowired
    private OpenAccountService openAccountService;

    @Autowired
    private CreateCustomerService createCustomerService;

    @Autowired
    private TransactionRunner transactionRunner;

    @Autowired
    private JdbcClient jdbc;

    private Account source;
    private Account target;

    @BeforeEach
    void openAccounts() {
        source = openAccountService.openAccount(TestCallers.employee(), TestCustomers.newCustomer(createCustomerService));
        target = openAccountService.openAccount(TestCallers.employee(), TestCustomers.newCustomer(createCustomerService));
    }

    private static Transfer transfer(Account source, Account target, UUID key) {
        return new Transfer(UUID.randomUUID(), source.id(), source.iban(), target.id(), target.iban(),
                Money.of(new BigDecimal("25.50"), Currency.getInstance("EUR")), Instant.now(), key);
    }

    @Test
    void savedTransferIsReadBackUnchanged() {
        Transfer transfer = transfer(source, target, UUID.randomUUID());

        repository.save(transfer);

        assertThat(repository.findByIdempotencyKey(source.id(), transfer.idempotencyKey())).contains(transfer);
        assertThat(storedTransfers()).isEqualTo(1);
    }

    @Test
    void returnsEmptyForAnotherKeyOrAnotherSourceAccount() {
        Transfer transfer = transfer(source, target, UUID.randomUUID());
        repository.save(transfer);

        assertThat(repository.findByIdempotencyKey(source.id(), UUID.randomUUID())).isEmpty();
        assertThat(repository.findByIdempotencyKey(target.id(), transfer.idempotencyKey())).isEmpty();
    }

    @Test
    void usedKeyOfTheSameSourceAccountIsAConflictAndRollsTheTransactionBack() {
        Transfer first = transfer(source, target, UUID.randomUUID());
        repository.save(first);
        Transfer other = transfer(source, target, UUID.randomUUID());

        assertThatThrownBy(() -> transactionRunner.inTransaction(() -> {
            repository.save(other);
            repository.save(transfer(source, target, first.idempotencyKey()));
            return null;
        })).isInstanceOf(ConcurrencyConflictException.class)
                .hasCauseInstanceOf(DataIntegrityViolationException.class);

        assertThat(repository.findByIdempotencyKey(source.id(), first.idempotencyKey())).contains(first);
        assertThat(repository.findByIdempotencyKey(source.id(), other.idempotencyKey())).isEmpty();
        assertThat(storedTransfers()).isEqualTo(1);
    }

    @Test
    void differentSourceAccountsCanUseTheSameKey() {
        UUID key = UUID.randomUUID();
        Transfer there = transfer(source, target, key);
        Transfer back = transfer(target, source, key);

        repository.save(there);
        repository.save(back);

        assertThat(repository.findByIdempotencyKey(source.id(), key)).contains(there);
        assertThat(repository.findByIdempotencyKey(target.id(), key)).contains(back);
    }

    /** Only a used idempotency key is a conflict; every other violation stays an internal error. */
    @Test
    void otherConstraintViolationsAreNotReportedAsAConflict() {
        Transfer unknownTarget = new Transfer(UUID.randomUUID(), source.id(), source.iban(),
                UUID.randomUUID(), target.iban(), Money.of(BigDecimal.TEN, Currency.getInstance("EUR")),
                Instant.now(), UUID.randomUUID());

        assertThatThrownBy(() -> repository.save(unknownTarget))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("fk_transfer_target");
    }

    /** A stored transfer is never overwritten, not even by one with the same id. */
    @Test
    void savingTheSameIdAgainDoesNotOverwriteTheTransfer() {
        Transfer first = transfer(source, target, UUID.randomUUID());
        repository.save(first);
        Transfer sameId = new Transfer(first.id(), source.id(), source.iban(), target.id(), target.iban(),
                Money.of(new BigDecimal("999.00"), Currency.getInstance("EUR")), Instant.now(), UUID.randomUUID());

        assertThatThrownBy(() -> repository.save(sameId)).isInstanceOf(DataIntegrityViolationException.class);

        assertThat(repository.findByIdempotencyKey(source.id(), first.idempotencyKey())).contains(first);
    }

    @Test
    void failedTransactionStoresNoTransfer() {
        assertThatThrownBy(() -> transactionRunner.inTransaction(() -> {
            repository.save(transfer(source, target, UUID.randomUUID()));
            throw new IllegalStateException("later step failed");
        })).hasMessage("later step failed");

        assertThat(storedTransfers()).isZero();
    }

    @Test
    void historyContainsOutgoingAndIncomingTransfersNewestFirst() {
        Instant start = Instant.parse("2026-12-27T10:00:00Z");
        Account other = openAccountService.openAccount(TestCallers.employee(), TestCustomers.newCustomer(createCustomerService));
        Transfer oldest = transfer(source, target, start);
        Transfer middle = transfer(target, source, start.plusSeconds(1));
        Transfer newest = transfer(source, other, start.plusSeconds(2));
        repository.save(middle);
        repository.save(newest);
        repository.save(oldest);
        repository.save(transfer(target, other, start.plusSeconds(3)));

        assertThat(repository.findByAccountId(source.id(), 0, 20)).containsExactly(newest, middle, oldest);
        assertThat(repository.findByAccountId(source.id(), 0, 2)).containsExactly(newest, middle);
        assertThat(repository.findByAccountId(source.id(), 1, 2)).containsExactly(oldest);
        assertThat(repository.findByAccountId(source.id(), 1_000_000, 100)).isEmpty();
    }

    /** With equal times, the id decides, so no transfer appears on two pages or on none. */
    @Test
    void transfersWithTheSameTimeArePagedWithoutGapsOrDuplicates() {
        Instant sameTime = Instant.parse("2026-12-27T10:00:00Z");
        List<Transfer> saved = new ArrayList<>();
        for (int i = 0; i < 7; i++) {
            Transfer transfer = transfer(source, target, sameTime);
            repository.save(transfer);
            saved.add(transfer);
        }

        List<Transfer> paged = new ArrayList<>();
        for (int page = 0; page < 4; page++) {
            paged.addAll(repository.findByAccountId(source.id(), page, 2));
        }

        assertThat(paged).containsExactlyInAnyOrderElementsOf(saved);
    }

    private static Transfer transfer(Account source, Account target, Instant executedAt) {
        return new Transfer(UUID.randomUUID(), source.id(), source.iban(), target.id(), target.iban(),
                Money.of(BigDecimal.TEN, Currency.getInstance("EUR")), executedAt, UUID.randomUUID());
    }

    // --- CHECK constraints: direct SQL cannot break the domain rules either ---

    @Test
    void tableRejectsInvalidRows() {
        assertRowRejected(target.id(), "0.00", "EUR", "ck_transfer_amount_positive");
        assertRowRejected(target.id(), "-1.00", "EUR", "ck_transfer_amount_positive");
        assertRowRejected(source.id(), "1.00", "EUR", "ck_transfer_not_self");
        assertRowRejected(target.id(), "1.00", "eur", "ck_transfer_currency_format");
        assertThat(storedTransfers()).isZero();
    }

    private void assertRowRejected(UUID targetId, String amount, String currency, String constraint) {
        assertThatThrownBy(() -> jdbc.sql("""
                        INSERT INTO transfer (id, source_account_id, source_iban, target_account_id, target_iban,
                                              amount, currency, executed_at, idempotency_key)
                        VALUES (gen_random_uuid(), ?, ?, ?, ?, ?, ?, now(), gen_random_uuid())""")
                .params(source.id(), source.iban().value(), targetId, target.iban().value(),
                        new BigDecimal(amount), currency)
                .update())
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining(constraint);
    }

    @Test
    void nullArgumentsAreRejected() {
        assertThatThrownBy(() -> repository.save(null)).isInstanceOf(NullPointerException.class)
                .hasMessage("transfer must not be null");
        assertThatThrownBy(() -> repository.findByIdempotencyKey(null, UUID.randomUUID()))
                .isInstanceOf(NullPointerException.class).hasMessage("sourceAccountId must not be null");
        assertThatThrownBy(() -> repository.findByIdempotencyKey(source.id(), null))
                .isInstanceOf(NullPointerException.class).hasMessage("idempotencyKey must not be null");
        assertThatThrownBy(() -> repository.findByAccountId(null, 0, 20))
                .isInstanceOf(NullPointerException.class).hasMessage("accountId must not be null");
    }

    private int storedTransfers() {
        return jdbc.sql("SELECT count(*) FROM transfer WHERE source_account_id = ?").param(source.id())
                .query(Integer.class).single();
    }
}
