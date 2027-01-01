package de.kontower.kontower.account.infrastructure.persistence;

import static org.assertj.core.api.Assertions.assertThat;

import de.kontower.kontower.account.application.AccountRepository;
import de.kontower.kontower.account.application.DepositService;
import de.kontower.kontower.account.application.OpenAccountService;
import de.kontower.kontower.account.domain.Account;
import de.kontower.kontower.account.domain.Iban;
import de.kontower.kontower.account.domain.Money;
import de.kontower.kontower.customer.application.CreateCustomerService;
import de.kontower.kontower.shared.application.Caller;
import de.kontower.kontower.shared.application.ConcurrencyConflictException;
import de.kontower.kontower.shared.application.TransactionRunner;
import de.kontower.kontower.support.customer.TestCustomers;
import de.kontower.kontower.support.postgres.PostgresIntegrationTest;
import java.math.BigDecimal;
import java.util.Currency;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.OptimisticLockingFailureException;

/**
 * {@link DepositService} against PostgreSQL in Docker: the stored {@code version} and a real
 * optimistic-locking conflict between two deposits.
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
    private TransactionRunner transactionRunner;

    @Autowired
    private SpringDataAccountRepository springDataRepository;

    @Test
    void everyDepositIncrementsTheEntityVersionByOne() {
        UUID id = openAccountService.openAccount(Caller.employee(), TestCustomers.newCustomer(createCustomerService)).id();
        assertRow(id, "0.00", 0);

        depositService.deposit(id, eur("100.00"));
        assertRow(id, "100.00", 1);

        depositService.deposit(id, eur("25.50"));
        assertRow(id, "125.50", 2);
    }

    /**
     * Two threads deposit at the same time and both read version 1 before either saves. PostgreSQL
     * lets one update through; the other finds no row with version 1 any more and is rolled back.
     */
    @Test
    void oneOfTwoConcurrentDepositsConflictsAndSucceedsWhenRetried() throws Exception {
        UUID id = openAccountService.openAccount(Caller.employee(), TestCustomers.newCustomer(createCustomerService)).id();
        depositService.deposit(id, eur("100.00"));
        AccountRepository bothReadFirst = new BothReadBeforeAnySaves(accountRepository);

        CompletableFuture<Throwable> fifty = depositInNewThread(bothReadFirst, id, "50.00");
        CompletableFuture<Throwable> thirty = depositInNewThread(bothReadFirst, id, "30.00");
        Throwable fiftyFailure = fifty.get(60, TimeUnit.SECONDS);
        Throwable thirtyFailure = thirty.get(60, TimeUnit.SECONDS);

        boolean fiftyWon = fiftyFailure == null;
        assertThat(fiftyWon ? thirtyFailure : fiftyFailure)
                .isInstanceOf(ConcurrencyConflictException.class)
                .hasCauseInstanceOf(OptimisticLockingFailureException.class);
        assertRow(id, fiftyWon ? "150.00" : "130.00", 2);

        depositService.deposit(id, eur(fiftyWon ? "30.00" : "50.00"));

        assertRow(id, "180.00", 3);
    }

    /** Runs the deposit in its own thread; completes with its exception, or null on success. */
    private CompletableFuture<Throwable> depositInNewThread(AccountRepository repository, UUID id, String amount) {
        CompletableFuture<Throwable> outcome = new CompletableFuture<>();
        DepositService service = new DepositService(repository, transactionRunner);
        new Thread(() -> {
            try {
                service.deposit(id, eur(amount));
                outcome.complete(null);
            } catch (Throwable e) {
                outcome.complete(e);
            }
        }).start();
        return outcome;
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
