package de.kontower.kontower.account.infrastructure.persistence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.kontower.kontower.account.application.DepositRepository;
import de.kontower.kontower.account.application.OpenAccountService;
import de.kontower.kontower.account.domain.Deposit;
import de.kontower.kontower.account.domain.Money;
import de.kontower.kontower.customer.application.CreateCustomerService;
import de.kontower.kontower.shared.application.ConcurrencyConflictException;
import de.kontower.kontower.shared.application.TransactionRunner;
import de.kontower.kontower.support.customer.TestCustomers;
import de.kontower.kontower.support.identity.TestCallers;
import de.kontower.kontower.support.postgres.PostgresIntegrationTest;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.Currency;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.simple.JdbcClient;

/** {@link JpaDepositRepositoryAdapter} and the constraints of the {@code deposit} table. */
@PostgresIntegrationTest
class JpaDepositRepositoryAdapterPostgresTest {

    @Autowired
    private DepositRepository repository;
    @Autowired
    private OpenAccountService openAccountService;
    @Autowired
    private CreateCustomerService createCustomerService;
    @Autowired
    private TransactionRunner transactionRunner;
    @Autowired
    private JdbcClient jdbc;

    private UUID accountId;

    @BeforeEach
    void openAccount() {
        accountId = newAccount();
    }

    private UUID newAccount() {
        return openAccountService.openAccount(
                TestCallers.employee(), TestCustomers.newCustomer(createCustomerService)).id();
    }

    private static Money eur(String amount) {
        return Money.of(new BigDecimal(amount), Currency.getInstance("EUR"));
    }

    private static Deposit deposit(UUID accountId, UUID key) {
        return new Deposit(UUID.randomUUID(), accountId, eur("25.50"), eur("125.50"), Instant.now(), key);
    }

    @Test
    void postgresProfileUsesTheJpaAdapter() {
        assertThat(repository).isInstanceOf(JpaDepositRepositoryAdapter.class);
    }

    @Test
    void savedDepositIsReadBackUnchangedOnlyWithItsAccountAndKey() {
        Deposit deposit = deposit(accountId, UUID.randomUUID());

        repository.save(deposit);

        assertThat(repository.findByIdempotencyKey(accountId, deposit.idempotencyKey())).contains(deposit);
        assertThat(repository.findByIdempotencyKey(accountId, UUID.randomUUID())).isEmpty();
        assertThat(repository.findByIdempotencyKey(newAccount(), deposit.idempotencyKey())).isEmpty();
    }

    @Test
    void usedKeyOfTheSameAccountIsAConflictAndRollsTheTransactionBack() {
        Deposit first = deposit(accountId, UUID.randomUUID());
        repository.save(first);
        Deposit other = deposit(accountId, UUID.randomUUID());

        assertThatThrownBy(() -> transactionRunner.inTransaction(() -> {
            repository.save(other);
            repository.save(deposit(accountId, first.idempotencyKey()));
            return null;
        })).isInstanceOf(ConcurrencyConflictException.class)
                .hasCauseInstanceOf(DataIntegrityViolationException.class);

        assertThat(repository.findByIdempotencyKey(accountId, first.idempotencyKey())).contains(first);
        assertThat(repository.findByIdempotencyKey(accountId, other.idempotencyKey())).isEmpty();
        assertThat(storedDeposits()).isEqualTo(1);
    }

    @Test
    void differentAccountsCanUseTheSameKey() {
        UUID key = UUID.randomUUID();
        Deposit first = deposit(accountId, key);
        Deposit second = deposit(newAccount(), key);

        repository.save(first);
        repository.save(second);

        assertThat(repository.findByIdempotencyKey(accountId, key)).contains(first);
        assertThat(repository.findByIdempotencyKey(second.accountId(), key)).contains(second);
    }

    /** Only a used idempotency key is a conflict; every other violation stays an internal error. */
    @Test
    void otherConstraintViolationsAreNotReportedAsAConflict() {
        assertThatThrownBy(() -> repository.save(deposit(UUID.randomUUID(), UUID.randomUUID())))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("fk_deposit_account");
    }

    @Test
    void savingTheSameIdAgainDoesNotOverwriteTheDeposit() {
        Deposit first = deposit(accountId, UUID.randomUUID());
        repository.save(first);
        Deposit sameId = new Deposit(
                first.id(), accountId, eur("999.00"), eur("999.00"), Instant.now(), UUID.randomUUID());

        assertThatThrownBy(() -> repository.save(sameId)).isInstanceOf(DataIntegrityViolationException.class);

        assertThat(repository.findByIdempotencyKey(accountId, first.idempotencyKey())).contains(first);
    }

    // --- CHECK constraints: direct SQL cannot break the domain rules either ---

    @Test
    void tableRejectsInvalidRows() {
        assertRowRejected("0.00", "10.00", "EUR", "ck_deposit_amount_positive");
        assertRowRejected("-1.00", "10.00", "EUR", "ck_deposit_amount_positive");
        assertRowRejected("1.00", "1.00", "eur", "ck_deposit_currency_format");
        assertRowRejected("10.00", "9.99", "EUR", "ck_deposit_balance_after");
        assertThat(storedDeposits()).isZero();

        insert("10.00", "10.00", "EUR");
        assertThat(storedDeposits()).isEqualTo(1);
    }

    private void assertRowRejected(String amount, String balanceAfter, String currency, String constraint) {
        assertThatThrownBy(() -> insert(amount, balanceAfter, currency))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining(constraint);
    }

    private void insert(String amount, String balanceAfter, String currency) {
        jdbc.sql("""
                        INSERT INTO deposit (id, account_id, amount, currency, balance_after, executed_at, idempotency_key)
                        VALUES (gen_random_uuid(), ?, ?, ?, ?, now(), gen_random_uuid())""")
                .params(accountId, new BigDecimal(amount), currency, new BigDecimal(balanceAfter))
                .update();
    }

    @Test
    void nullArgumentsAreRejected() {
        assertThatThrownBy(() -> repository.save(null)).isInstanceOf(NullPointerException.class)
                .hasMessage("deposit must not be null");
        assertThatThrownBy(() -> repository.findByIdempotencyKey(null, UUID.randomUUID()))
                .isInstanceOf(NullPointerException.class).hasMessage("accountId must not be null");
        assertThatThrownBy(() -> repository.findByIdempotencyKey(accountId, null))
                .isInstanceOf(NullPointerException.class).hasMessage("idempotencyKey must not be null");
    }

    private int storedDeposits() {
        return jdbc.sql("SELECT count(*) FROM deposit WHERE account_id = ?").param(accountId)
                .query(Integer.class).single();
    }
}
