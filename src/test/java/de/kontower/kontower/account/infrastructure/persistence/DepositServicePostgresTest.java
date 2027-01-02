package de.kontower.kontower.account.infrastructure.persistence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.kontower.kontower.account.application.AccountRepository;
import de.kontower.kontower.account.application.DepositRepository;
import de.kontower.kontower.account.application.DepositService;
import de.kontower.kontower.account.application.IdempotencyKeyReusedException;
import de.kontower.kontower.account.application.LedgerRepository;
import de.kontower.kontower.account.application.OpenAccountService;
import de.kontower.kontower.account.domain.Account;
import de.kontower.kontower.account.domain.Deposit;
import de.kontower.kontower.account.domain.Iban;
import de.kontower.kontower.account.domain.LedgerTransaction;
import de.kontower.kontower.account.domain.Money;
import de.kontower.kontower.customer.application.CreateCustomerService;
import de.kontower.kontower.shared.application.Caller;
import de.kontower.kontower.shared.application.ConcurrencyConflictException;
import de.kontower.kontower.shared.application.TransactionRunner;
import de.kontower.kontower.support.customer.TestCustomers;
import de.kontower.kontower.support.identity.TestCallers;
import de.kontower.kontower.support.postgres.PostgresIntegrationTest;
import java.math.BigDecimal;
import java.time.Clock;
import java.util.Currency;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.jdbc.core.simple.JdbcClient;

/**
 * {@link DepositService} against PostgreSQL in Docker: the stored {@code version}, rollback, repeated
 * requests and real conflicts between two deposits.
 */
@PostgresIntegrationTest
class DepositServicePostgresTest {

    private static final Currency EUR = Currency.getInstance("EUR");

    @Autowired
    private OpenAccountService openAccountService;

    @Autowired
    private CreateCustomerService createCustomerService;

    @Autowired
    private DepositService depositService;

    @Autowired
    private AccountRepository accountRepository;

    @Autowired
    private DepositRepository depositRepository;

    @Autowired
    private LedgerRepository ledgerRepository;

    @Autowired
    private JdbcClient jdbc;

    @Autowired
    private TransactionRunner transactionRunner;

    @Autowired
    private SpringDataAccountRepository springDataRepository;

    @Test
    void everyDepositIncrementsTheEntityVersionByOne() {
        UUID id = openAccount();
        assertRow(id, "0.00", 0);

        depositService.deposit(TestCallers.employee(), id, eur("100.00"), UUID.randomUUID());
        assertRow(id, "100.00", 1);

        depositService.deposit(TestCallers.employee(), id, eur("25.50"), UUID.randomUUID());
        assertRow(id, "125.50", 2);
    }

    /**
     * Two threads deposit at the same time and both read version 1 before either saves. PostgreSQL
     * lets one update through; the other finds no row with version 1 any more and is rolled back.
     */
    @Test
    void oneOfTwoConcurrentDepositsConflictsAndSucceedsWhenRetried() throws Exception {
        UUID id = openAccount();
        depositService.deposit(TestCallers.employee(), id, eur("100.00"), UUID.randomUUID());
        AccountRepository bothReadFirst = new BothReadBeforeAnySaves(accountRepository);

        CompletableFuture<Throwable> fifty = failureInNewThread(bothReadFirst, id, "50.00", UUID.randomUUID());
        CompletableFuture<Throwable> thirty = failureInNewThread(bothReadFirst, id, "30.00", UUID.randomUUID());
        Throwable fiftyFailure = fifty.get(60, TimeUnit.SECONDS);
        Throwable thirtyFailure = thirty.get(60, TimeUnit.SECONDS);

        boolean fiftyWon = fiftyFailure == null;
        assertThat(fiftyWon ? thirtyFailure : fiftyFailure)
                .isInstanceOf(ConcurrencyConflictException.class)
                .hasCauseInstanceOf(OptimisticLockingFailureException.class);
        assertRow(id, fiftyWon ? "150.00" : "130.00", 2);

        depositService.deposit(TestCallers.employee(), id, eur(fiftyWon ? "30.00" : "50.00"), UUID.randomUUID());

        assertRow(id, "180.00", 3);
    }

    // --- one transaction ---

    /** The balance is already written when storing the deposit fails. */
    @Test
    void failureWhileStoringTheDepositRollsBackTheBalanceAndTheKeyCanBeUsedAgain() {
        UUID id = openAccount();
        UUID key = UUID.randomUUID();
        AtomicReference<BigDecimal> balanceInTransaction = new AtomicReference<>();
        DepositService failing = service(accountRepository, new ForwardingDepositRepository(depositRepository) {
            @Override
            public void save(Deposit deposit) {
                super.save(deposit);
                balanceInTransaction.set(storedBalance(id));
                throw new IllegalStateException("storage failed");
            }
        });

        assertThatThrownBy(() -> failing.deposit(TestCallers.employee(), id, eur("10.00"), key))
                .hasMessage("storage failed");

        assertThat(balanceInTransaction.get()).isEqualByComparingTo("10.00");
        assertRow(id, "0.00", 0);
        assertThat(storedDeposits(id)).isZero();
        assertThat(postedDeposits(id)).isZero();

        depositService.deposit(TestCallers.employee(), id, eur("20.00"), key);
        assertRow(id, "20.00", 1);
        assertThat(storedDeposits(id)).isEqualTo(1);
        assertThat(postedDeposits(id)).isEqualTo(1);
    }

    /** Balance and deposit are already written when storing the ledger transaction fails. */
    @Test
    void failureOfTheLedgerRollsBackTheBalanceAndTheDeposit() {
        assertLedgerFailureRollsBackEverything("ledger failed", transaction -> {
            throw new IllegalStateException("ledger failed");
        });
    }

    @Test
    void failureAfterTheLedgerIsStoredRollsBackEverything() {
        assertLedgerFailureRollsBackEverything("later step failed", transaction -> {
            ledgerRepository.save(transaction);
            throw new IllegalStateException("later step failed");
        });
    }

    /** Every statement succeeds; only the check of the database at commit finds the additional entry. */
    @Test
    void failureOfTheLedgerCheckAtCommitRollsBackEverything() {
        assertLedgerFailureRollsBackEverything("has 3 entries instead of 2", transaction -> {
            ledgerRepository.save(transaction);
            jdbc.sql("INSERT INTO ledger_entry (transaction_id, line_no, ledger_account, direction, amount, currency)"
                    + " VALUES (?, 3, 'COUNTER_CASH', 'DEBIT', 1.00, 'EUR')").param(transaction.id()).update();
        });
    }

    private void assertLedgerFailureRollsBackEverything(String message, Consumer<LedgerTransaction> save) {
        UUID id = openAccount();
        UUID key = UUID.randomUUID();
        AtomicReference<String> storedInTransaction = new AtomicReference<>();
        DepositService failing = new DepositService(accountRepository, depositRepository,
                new ForwardingLedgerRepository(ledgerRepository) {
                    @Override
                    public void save(LedgerTransaction transaction) {
                        storedInTransaction.set(storedBalance(id) + ", deposits: " + storedDeposits(id));
                        save.accept(transaction);
                    }
                }, transactionRunner, Clock.systemUTC());

        assertThatThrownBy(() -> failing.deposit(TestCallers.employee(), id, eur("10.00"), key))
                .hasStackTraceContaining(message);

        assertThat(storedInTransaction).hasValue("10.00, deposits: 1");
        assertRow(id, "0.00", 0);
        assertThat(storedDeposits(id)).isZero();
        assertThat(postedDeposits(id)).isZero();

        depositService.deposit(TestCallers.employee(), id, eur("20.00"), key);
        assertRow(id, "20.00", 1);
        assertThat(storedDeposits(id)).isEqualTo(1);
        assertThat(postedDeposits(id)).isEqualTo(1);
    }

    // --- ledger ---

    @Test
    void depositIsPostedWithTwoEntriesAndTheUserWhoStartedIt() {
        UUID id = openAccount();
        Caller employee = TestCallers.employee();

        Deposit deposit = depositService.deposit(employee, id, eur("25.50"), UUID.randomUUID()).deposit();

        UUID ledgerTransactionId = jdbc.sql("SELECT id FROM ledger_transaction WHERE deposit_id = ?")
                .param(deposit.id()).query(UUID.class).single();
        assertThat(ledgerRepository.findById(ledgerTransactionId))
                .contains(LedgerTransaction.deposit(ledgerTransactionId, deposit, employee.userId()));
        assertThat(jdbc.sql("""
                        SELECT ledger_account || ' ' || direction || ' ' || amount || ' ' || currency
                               || ' ' || coalesce(account_id::text, '-')
                        FROM ledger_entry WHERE transaction_id = ? ORDER BY line_no""")
                .param(ledgerTransactionId).query(String.class).list()).containsExactly(
                        "COUNTER_CASH DEBIT 25.50 EUR -", "CUSTOMER_DEPOSITS CREDIT 25.50 EUR " + id);
    }

    /** The repeated request comes from another employee; the ledger keeps the one who made the deposit. */
    @Test
    void repeatedOrRejectedRequestPostsNothing() {
        UUID id = openAccount();
        UUID key = UUID.randomUUID();
        Caller first = TestCallers.employee();
        Deposit deposit = depositService.deposit(first, id, eur("25.50"), key).deposit();

        assertThat(depositService.deposit(TestCallers.employee(), id, eur("25.50"), key).deposit()).isEqualTo(deposit);
        assertThatThrownBy(() -> depositService.deposit(TestCallers.employee(), id, eur("30.00"), key))
                .isInstanceOf(IdempotencyKeyReusedException.class);

        assertRow(id, "25.50", 1);
        assertThat(postedDeposits(id)).isEqualTo(1);
        assertThat(jdbc.sql("SELECT initiated_by FROM ledger_transaction WHERE deposit_id = ?")
                .param(deposit.id()).query(UUID.class).single()).isEqualTo(first.userId());
    }

    // --- repeated requests ---

    @Test
    void repeatedRequestReturnsTheStoredDepositEvenIfTheAccountIsClosedMeanwhile() {
        UUID id = openAccount();
        UUID key = UUID.randomUUID();
        Deposit first = depositService.deposit(TestCallers.employee(), id, eur("25.50"), key).deposit();
        Account account = accountRepository.findById(id).orElseThrow();
        account.withdraw(eur("25.50"));
        account.close();
        accountRepository.save(account);

        assertThat(depositService.deposit(TestCallers.employee(), id, eur("25.50"), key).deposit()).isEqualTo(first);

        assertThat(first.balanceAfter()).isEqualTo(eur("25.50"));
        assertRow(id, "0.00", 2);
        assertThat(storedDeposits(id)).isEqualTo(1);
        assertThat(postedDeposits(id)).isEqualTo(1);
    }

    /** Both read the account and find no deposit before either saves; optimistic locking stops the second. */
    @Test
    void parallelRequestsWithTheSameKeyBothGetTheSameDeposit() throws Exception {
        UUID id = openAccount();
        UUID key = UUID.randomUUID();
        AtomicInteger conflicts = new AtomicInteger();
        DepositService service = service(countingConflicts(conflicts), new BothLookUpTheKeyBeforeAnySaves(depositRepository));

        CompletableFuture<Deposit> one = inNewThread(service, id, "10.00", key);
        CompletableFuture<Deposit> two = inNewThread(service, id, "10.00", key);

        assertThat(one.get(60, TimeUnit.SECONDS)).isEqualTo(two.get(60, TimeUnit.SECONDS));
        assertThat(conflicts).hasValue(1);
        assertRow(id, "10.00", 1);
        assertThat(storedDeposits(id)).isEqualTo(1);
        assertThat(postedDeposits(id)).isEqualTo(1);
    }

    @Test
    void parallelRequestsWithTheSameKeyButOtherContentStoreOnlyOneDeposit() throws Exception {
        UUID id = openAccount();
        UUID key = UUID.randomUUID();
        DepositService service = service(accountRepository, new BothLookUpTheKeyBeforeAnySaves(depositRepository));

        CompletableFuture<Throwable> ten = failureOf(inNewThread(service, id, "10.00", key));
        CompletableFuture<Throwable> thirty = failureOf(inNewThread(service, id, "30.00", key));
        Throwable tenFailure = ten.get(60, TimeUnit.SECONDS);
        Throwable thirtyFailure = thirty.get(60, TimeUnit.SECONDS);

        boolean tenWon = tenFailure == null;
        assertThat(tenWon ? thirtyFailure : tenFailure).isInstanceOf(IdempotencyKeyReusedException.class);
        assertRow(id, tenWon ? "10.00" : "30.00", 1);
        assertThat(storedDeposits(id)).isEqualTo(1);
        assertThat(postedDeposits(id)).isEqualTo(1);
    }

    /** The second line of defence: here the account is not stale, so only the constraint can stop it. */
    @Test
    void uniqueConstraintStopsARepeatedRequestThatMissedTheFirstDeposit() {
        UUID id = openAccount();
        UUID key = UUID.randomUUID();
        Deposit first = depositService.deposit(TestCallers.employee(), id, eur("10.00"), key).deposit();
        AtomicInteger lookups = new AtomicInteger();
        AtomicBoolean constraintReached = new AtomicBoolean();
        DepositService service = service(accountRepository, new ForwardingDepositRepository(depositRepository) {
            @Override
            public Optional<Deposit> findByIdempotencyKey(UUID accountId, UUID idempotencyKey) {
                return lookups.incrementAndGet() == 1
                        ? Optional.empty()
                        : super.findByIdempotencyKey(accountId, idempotencyKey);
            }

            @Override
            public void save(Deposit deposit) {
                try {
                    super.save(deposit);
                } catch (ConcurrencyConflictException e) {
                    constraintReached.set(true);
                    throw e;
                }
            }
        });

        assertThat(service.deposit(TestCallers.employee(), id, eur("10.00"), key).deposit()).isEqualTo(first);

        assertThat(constraintReached).isTrue();
        assertRow(id, "10.00", 1);
        assertThat(storedDeposits(id)).isEqualTo(1);
        assertThat(postedDeposits(id)).isEqualTo(1);
    }

    // --- helpers ---

    private UUID openAccount() {
        return openAccountService.openAccount(
                TestCallers.employee(), TestCustomers.newCustomer(createCustomerService)).id();
    }

    private DepositService service(AccountRepository accounts, DepositRepository deposits) {
        return new DepositService(accounts, deposits, ledgerRepository, transactionRunner, Clock.systemUTC());
    }

    /** Completes with the exception of the deposit, or null on success. */
    private CompletableFuture<Throwable> failureInNewThread(
            AccountRepository repository, UUID id, String amount, UUID key) {
        return failureOf(inNewThread(service(repository, depositRepository), id, amount, key));
    }

    private static CompletableFuture<Throwable> failureOf(CompletableFuture<Deposit> deposit) {
        return deposit.handle((result, failure) -> failure);
    }

    private static CompletableFuture<Deposit> inNewThread(DepositService service, UUID id, String amount, UUID key) {
        CompletableFuture<Deposit> outcome = new CompletableFuture<>();
        new Thread(() -> {
            try {
                outcome.complete(service.deposit(TestCallers.employee(), id, eur(amount), key).deposit());
            } catch (Throwable e) {
                outcome.completeExceptionally(e);
            }
        }).start();
        return outcome;
    }

    private AccountRepository countingConflicts(AtomicInteger conflicts) {
        return new ForwardingAccountRepository(accountRepository) {
            @Override
            public void save(Account account) {
                try {
                    super.save(account);
                } catch (OptimisticLockingFailureException e) {
                    conflicts.incrementAndGet();
                    throw e;
                }
            }
        };
    }

    private BigDecimal storedBalance(UUID id) {
        return jdbc.sql("SELECT balance_amount FROM account WHERE id = ?").param(id).query(BigDecimal.class).single();
    }

    private int storedDeposits(UUID id) {
        return jdbc.sql("SELECT count(*) FROM deposit WHERE account_id = ?").param(id).query(Integer.class).single();
    }

    /** Ledger transactions of deposits into this account, found by their entries. */
    private int postedDeposits(UUID id) {
        return jdbc.sql("""
                        SELECT count(DISTINCT t.id) FROM ledger_transaction t
                        JOIN ledger_entry e ON e.transaction_id = t.id
                        WHERE t.type = 'DEPOSIT' AND e.account_id = ?""")
                .param(id).query(Integer.class).single();
    }

    /** The first two lookups return only after both have been made; later lookups do not wait. */
    private static final class BothLookUpTheKeyBeforeAnySaves extends ForwardingDepositRepository {
        private final CyclicBarrier bothLookedUp = new CyclicBarrier(2);
        private final AtomicInteger lookups = new AtomicInteger();

        BothLookUpTheKeyBeforeAnySaves(DepositRepository delegate) {
            super(delegate);
        }

        @Override
        public Optional<Deposit> findByIdempotencyKey(UUID accountId, UUID idempotencyKey) {
            Optional<Deposit> found = super.findByIdempotencyKey(accountId, idempotencyKey);
            if (lookups.incrementAndGet() <= 2) {
                try {
                    bothLookedUp.await(30, TimeUnit.SECONDS);
                } catch (Exception e) {
                    throw new IllegalStateException("the other deposit did not look up the key", e);
                }
            }
            return found;
        }
    }

    private void assertRow(UUID id, String balance, long version) {
        AccountJpaEntity row = springDataRepository.findById(id).orElseThrow();
        assertThat(row.getBalanceAmount()).isEqualByComparingTo(balance);
        assertThat(row.getVersion()).isEqualTo(version);
    }

    private static Money eur(String amount) {
        return Money.of(new BigDecimal(amount), EUR);
    }

    /** The real repository, except that {@code findById} returns only after two threads have read. */
    private static final class BothReadBeforeAnySaves implements AccountRepository {
        private final AccountRepository delegate;
        private final CyclicBarrier bothHaveRead = new CyclicBarrier(2);

        BothReadBeforeAnySaves(AccountRepository delegate) {
            this.delegate = delegate;
        }

        @Override
        public Optional<Account> findById(UUID id) {
            Optional<Account> account = delegate.findById(id);
            try {
                bothHaveRead.await(30, TimeUnit.SECONDS);
            } catch (Exception e) {
                throw new IllegalStateException("the other deposit did not read the account", e);
            }
            return account;
        }

        @Override
        public void save(Account account) {
            delegate.save(account);
        }

        @Override
        public boolean existsByIban(Iban iban) {
            return delegate.existsByIban(iban);
        }

        @Override
        public Optional<Account> findByIban(Iban iban) {
            return delegate.findByIban(iban);
        }
    }
}
