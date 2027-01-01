package de.kontower.kontower.account.infrastructure.persistence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.kontower.kontower.account.application.AccountRepository;
import de.kontower.kontower.account.application.DepositService;
import de.kontower.kontower.account.application.IdempotencyKeyReusedException;
import de.kontower.kontower.account.application.OpenAccountService;
import de.kontower.kontower.account.application.TransferRepository;
import de.kontower.kontower.account.application.TransferService;
import de.kontower.kontower.account.domain.Account;
import de.kontower.kontower.account.domain.Iban;
import de.kontower.kontower.account.domain.InsufficientFundsException;
import de.kontower.kontower.account.domain.Money;
import de.kontower.kontower.account.domain.Transfer;
import de.kontower.kontower.customer.application.CreateCustomerService;
import de.kontower.kontower.shared.application.Caller;
import de.kontower.kontower.shared.application.ConcurrencyConflictException;
import de.kontower.kontower.shared.application.TransactionRunner;
import de.kontower.kontower.support.customer.TestCustomers;
import de.kontower.kontower.support.postgres.PostgresIntegrationTest;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Currency;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.CannotAcquireLockException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.jdbc.core.simple.JdbcClient;

/**
 * {@link TransferService} against PostgreSQL in Docker: rollback, repeated requests, optimistic
 * locking and deadlocks with real transactions.
 * <p>
 * Every test starts with two new accounts, each with a balance of 100.00 and version 1, and
 * checks the rows with SQL after all transactions have ended.
 */
@PostgresIntegrationTest
@Timeout(60)
class TransferServicePostgresTest {

    private static final long WAIT_SECONDS = 30;

    @Autowired
    private OpenAccountService openAccountService;

    @Autowired
    private CreateCustomerService createCustomerService;

    @Autowired
    private DepositService depositService;

    @Autowired
    private TransferService transferService;

    @Autowired
    private AccountRepository accountRepository;

    @Autowired
    private TransferRepository transferRepository;

    @Autowired
    private TransactionRunner transactionRunner;

    @Autowired
    private JdbcClient jdbc;

    private Account a;
    private Account b;

    @BeforeEach
    void openAccounts() {
        a = openAccountWith100();
        b = openAccountWith100();
        assertAccounts("100.00", "100.00", 1);
    }

    private Account openAccountWith100() {
        Account account = openAccountService.openAccount(Caller.employee(), TestCustomers.newCustomer(createCustomerService));
        return depositService.deposit(account.id(), eur("100.00"));
    }

    private static Caller ownerOf(Account account) {
        return Caller.customer(account.customerId());
    }

    // --- one transaction ---

    @Test
    void storesBothBalancesAndTheTransfer() {
        Transfer transfer = transferService.transfer(ownerOf(a), a.id(), b.iban(), eur("10.00"), UUID.randomUUID());

        assertAccounts("90.00", "110.00", 2);
        assertThat(storedTransferIds()).containsExactly(transfer.id());
    }

    @Test
    void failureWhileStoringTheTransferRollsBackBothAccounts() {
        TransferService failing = service(accountRepository, new ForwardingTransferRepository(transferRepository) {
            @Override
            public void save(Transfer transfer) {
                super.save(transfer);
                throw new IllegalStateException("storage failed");
            }
        });

        assertThatThrownBy(() -> failing.transfer(ownerOf(a), a.id(), b.iban(), eur("10.00"), UUID.randomUUID()))
                .hasMessage("storage failed");

        assertNothingChanged();
    }

    @Test
    void failureWhileSavingTheSecondAccountRollsBackTheFirst() {
        AtomicInteger saves = new AtomicInteger();
        TransferService failing = service(new ForwardingAccountRepository(accountRepository) {
            @Override
            public void save(Account account) {
                if (saves.incrementAndGet() == 2) {
                    throw new IllegalStateException("storage failed");
                }
                super.save(account);
            }
        }, transferRepository);

        assertThatThrownBy(() -> failing.transfer(ownerOf(a), a.id(), b.iban(), eur("10.00"), UUID.randomUUID()))
                .hasMessage("storage failed");

        assertNothingChanged();
    }

    // --- repeated requests ---

    @Test
    void repeatedRequestReturnsTheStoredTransferEvenIfTheSourceIsClosedMeanwhile() {
        UUID key = UUID.randomUUID();
        Transfer first = transferService.transfer(ownerOf(a), a.id(), b.iban(), eur("100.00"), key);
        Account source = accountRepository.findById(a.id()).orElseThrow();
        source.close();
        accountRepository.save(source);

        assertThat(transferService.transfer(ownerOf(a), a.id(), b.iban(), eur("100.00"), key)).isEqualTo(first);

        assertThat(balance(a)).isEqualByComparingTo("0.00");
        assertThat(balance(b)).isEqualByComparingTo("200.00");
        assertThat(storedTransferIds()).containsExactly(first.id());
    }

    /** Both requests look for the key, find nothing and only then go on. */
    @Test
    void parallelRequestsWithTheSameKeyBothGetTheSameTransfer() throws Exception {
        TransferService service = service(accountRepository, new BothLookUpTheKeyBeforeAnySaves(transferRepository));
        UUID key = UUID.randomUUID();

        CompletableFuture<Transfer> first = async(() -> service.transfer(ownerOf(a), a.id(), b.iban(), eur("10.00"), key));
        CompletableFuture<Transfer> second = async(() -> service.transfer(ownerOf(a), a.id(), b.iban(), eur("10.00"), key));

        Transfer transfer = first.get(WAIT_SECONDS, TimeUnit.SECONDS);
        assertThat(second.get(WAIT_SECONDS, TimeUnit.SECONDS)).isEqualTo(transfer);
        assertAccounts("90.00", "110.00", 2);
        assertThat(storedTransferIds()).containsExactly(transfer.id());
    }

    @Test
    void parallelRequestsWithTheSameKeyButOtherContentStoreOnlyOneTransfer() throws Exception {
        TransferService service = service(accountRepository, new BothLookUpTheKeyBeforeAnySaves(transferRepository));
        UUID key = UUID.randomUUID();

        CompletableFuture<Transfer> ten = async(() -> service.transfer(ownerOf(a), a.id(), b.iban(), eur("10.00"), key));
        CompletableFuture<Transfer> thirty = async(() -> service.transfer(ownerOf(a), a.id(), b.iban(), eur("30.00"), key));
        Throwable tenFailure = failureOf(ten);
        Throwable thirtyFailure = failureOf(thirty);

        boolean tenWon = tenFailure == null;
        assertThat(tenWon ? thirtyFailure : tenFailure).isInstanceOf(IdempotencyKeyReusedException.class);
        assertAccounts(tenWon ? "90.00" : "70.00", tenWon ? "110.00" : "130.00", 2);
        assertThat(storedTransferIds()).containsExactly((tenWon ? ten : thirty).join().id());
    }

    /**
     * The second line of defence. The first lookup is made blind on purpose, so the request works
     * with current versions and only the unique constraint can stop it.
     */
    @Test
    void uniqueConstraintStopsARepeatedRequestThatMissedTheFirstTransfer() {
        UUID key = UUID.randomUUID();
        Transfer first = transferService.transfer(ownerOf(a), a.id(), b.iban(), eur("10.00"), key);
        AtomicInteger lookups = new AtomicInteger();
        AtomicBoolean constraintReached = new AtomicBoolean();
        TransferService service = service(accountRepository, new ForwardingTransferRepository(transferRepository) {
            @Override
            public Optional<Transfer> findByIdempotencyKey(UUID sourceAccountId, UUID idempotencyKey) {
                return lookups.incrementAndGet() == 1
                        ? Optional.empty()
                        : super.findByIdempotencyKey(sourceAccountId, idempotencyKey);
            }

            @Override
            public void save(Transfer transfer) {
                try {
                    super.save(transfer);
                } catch (ConcurrencyConflictException e) {
                    constraintReached.set(true);
                    throw e;
                }
            }
        });

        assertThat(service.transfer(ownerOf(a), a.id(), b.iban(), eur("10.00"), key)).isEqualTo(first);

        assertThat(constraintReached).isTrue();
        assertAccounts("90.00", "110.00", 2);
        assertThat(storedTransferIds()).containsExactly(first.id());
    }

    // --- optimistic locking ---

    @Test
    void balanceThatCoversOnlyOneOfTwoParallelTransfersIsSpentOnce() throws Exception {
        TransferService service = service(accountRepository, new BothLookUpTheKeyBeforeAnySaves(transferRepository));
        UUID firstKey = UUID.randomUUID();
        UUID secondKey = UUID.randomUUID();

        CompletableFuture<Transfer> first = async(() -> service.transfer(ownerOf(a), a.id(), b.iban(), eur("80.00"), firstKey));
        CompletableFuture<Transfer> second = async(() -> service.transfer(ownerOf(a), a.id(), b.iban(), eur("80.00"), secondKey));
        Throwable firstFailure = failureOf(first);
        Throwable secondFailure = failureOf(second);

        assertThat(firstFailure == null).isNotEqualTo(secondFailure == null);
        assertOptimisticLockingConflict(firstFailure == null ? secondFailure : firstFailure);
        assertAccounts("20.00", "180.00", 2);
        assertThat(storedTransferIds()).hasSize(1);

        UUID loserKey = firstFailure == null ? secondKey : firstKey;
        assertThatThrownBy(() -> transferService.transfer(ownerOf(a), a.id(), b.iban(), eur("80.00"), loserKey))
                .isInstanceOf(InsufficientFundsException.class);
        assertAccounts("20.00", "180.00", 2);
    }

    /** A deposit commits after the transfer has read the accounts. */
    @Test
    void depositDuringATransferIsNotOverwritten() {
        AtomicBoolean deposited = new AtomicBoolean();
        TransferService service = service(new ForwardingAccountRepository(accountRepository) {
            @Override
            public void save(Account account) {
                if (deposited.compareAndSet(false, true)) {
                    async(() -> depositService.deposit(b.id(), eur("5.00"))).orTimeout(WAIT_SECONDS, TimeUnit.SECONDS)
                            .join();
                }
                super.save(account);
            }
        }, transferRepository);
        UUID key = UUID.randomUUID();

        assertThatThrownBy(() -> service.transfer(ownerOf(a), a.id(), b.iban(), eur("10.00"), key))
                .satisfies(TransferServicePostgresTest::assertOptimisticLockingConflict);
        assertThat(balance(a)).isEqualByComparingTo("100.00");
        assertThat(balance(b)).isEqualByComparingTo("105.00");
        assertThat(storedTransferIds()).isEmpty();

        service.transfer(ownerOf(a), a.id(), b.iban(), eur("10.00"), key);
        assertThat(balance(a)).isEqualByComparingTo("90.00");
        assertThat(balance(b)).isEqualByComparingTo("115.00");
    }

    // --- deadlocks ---

    /**
     * A to B stops after saving its first account. B to A must then wait for that same row, before
     * it holds any lock itself. So the two can never wait for each other.
     */
    @Test
    void oppositeTransfersWaitForEachOtherInsteadOfDeadlocking() throws Exception {
        CountDownLatch firstRowLocked = new CountDownLatch(1);
        CountDownLatch goOn = new CountDownLatch(1);
        TransferService pausing = service(new ForwardingAccountRepository(accountRepository) {
            @Override
            public void save(Account account) {
                super.save(account);
                firstRowLocked.countDown();
                await(goOn);
            }
        }, transferRepository);
        AtomicBoolean backSavedAnAccount = new AtomicBoolean();
        TransferService observed = service(new ForwardingAccountRepository(accountRepository) {
            @Override
            public void save(Account account) {
                super.save(account);
                backSavedAnAccount.set(true);
            }
        }, transferRepository);
        UUID backKey = UUID.randomUUID();

        CompletableFuture<Transfer> there =
                async(() -> pausing.transfer(ownerOf(a), a.id(), b.iban(), eur("10.00"), UUID.randomUUID()));
        CompletableFuture<Transfer> back;
        try {
            await(firstRowLocked);
            back = async(() -> observed.transfer(ownerOf(b), b.id(), a.iban(), eur("30.00"), backKey));
            awaitASessionWaitingForALock();
            assertThat(backSavedAnAccount).isFalse();
        } finally {
            goOn.countDown();
        }
        Transfer first = there.get(WAIT_SECONDS, TimeUnit.SECONDS);
        assertOptimisticLockingConflict(failureOf(back));

        assertAccounts("90.00", "110.00", 2);
        assertThat(storedTransferIds()).containsExactly(first.id());

        Transfer retried = transferService.transfer(ownerOf(b), b.id(), a.iban(), eur("30.00"), backKey);
        assertAccounts("120.00", "80.00", 3);
        assertThat(storedTransferIds()).containsExactlyInAnyOrder(first.id(), retried.id());
    }

    /**
     * Counter-example without {@link TransferService}: the same two transfers, but each saves its
     * source account first. PostgreSQL finds a real deadlock and cancels one of them.
     */
    @Test
    void savingInOppositeOrderWouldDeadlock() throws Exception {
        CyclicBarrier bothHoldOneRow = new CyclicBarrier(2);

        CompletableFuture<Transfer> there = async(() -> transferSavingSourceFirst(a, b, "10.00", bothHoldOneRow));
        CompletableFuture<Transfer> back = async(() -> transferSavingSourceFirst(b, a, "30.00", bothHoldOneRow));
        Throwable thereFailure = failureOf(there);
        Throwable backFailure = failureOf(back);

        boolean thereWon = thereFailure == null;
        assertThat(thereWon ? backFailure : thereFailure)
                .isInstanceOf(ConcurrencyConflictException.class)
                .hasCauseInstanceOf(CannotAcquireLockException.class)
                .hasStackTraceContaining("deadlock detected");
        assertAccounts(thereWon ? "90.00" : "130.00", thereWon ? "110.00" : "70.00", 2);
        assertThat(storedTransferIds()).containsExactly((thereWon ? there : back).join().id());
    }

    private Transfer transferSavingSourceFirst(Account from, Account to, String amount, CyclicBarrier bothHoldOneRow) {
        return transactionRunner.inTransaction(() -> {
            Account source = accountRepository.findById(from.id()).orElseThrow();
            Account target = accountRepository.findById(to.id()).orElseThrow();
            source.transferTo(target, eur(amount));
            accountRepository.save(source);
            await(bothHoldOneRow);
            accountRepository.save(target);
            Transfer transfer = new Transfer(UUID.randomUUID(), source.id(), source.iban(), target.id(),
                    target.iban(), eur(amount), Instant.now(), UUID.randomUUID());
            transferRepository.save(transfer);
            return transfer;
        });
    }

    /** Eight clients in both directions; a client repeats a conflict with the same key. */
    @Test
    void manyParallelTransfersInBothDirectionsLoseNothingAndNeverDeadlock() throws Exception {
        int clients = 8;
        int transfersPerClient = 10;
        AtomicInteger deadlocks = new AtomicInteger();
        List<CompletableFuture<Void>> running = new ArrayList<>();
        for (int client = 0; client < clients; client++) {
            boolean fromA = client % 2 == 0;
            running.add(async(() -> {
                for (int i = 0; i < transfersPerClient; i++) {
                    transferWithRetry(fromA ? a : b, fromA ? b.iban() : a.iban(), fromA ? "1.00" : "0.50", deadlocks);
                }
                return null;
            }));
        }
        CompletableFuture.allOf(running.toArray(CompletableFuture[]::new)).get(50, TimeUnit.SECONDS);

        // 40 x 1.00 from a to b and 40 x 0.50 back; every transfer changes both versions once
        assertAccounts("80.00", "120.00", 81);
        assertThat(storedTransferIds()).hasSize(80);
        assertThat(deadlocks).hasValue(0);
    }

    private void transferWithRetry(Account from, Iban to, String amount, AtomicInteger deadlocks) {
        UUID key = UUID.randomUUID();
        for (int attempt = 1; ; attempt++) {
            try {
                transferService.transfer(ownerOf(from), from.id(), to, eur(amount), key);
                return;
            } catch (ConcurrencyConflictException e) {
                if (e.getCause() instanceof CannotAcquireLockException) {
                    deadlocks.incrementAndGet();
                }
                if (attempt == 500) {
                    throw e;
                }
                sleep(ThreadLocalRandom.current().nextLong(1, 10));
            }
        }
    }

    // --- helpers ---

    private TransferService service(AccountRepository accounts, TransferRepository transfers) {
        return new TransferService(accounts, transfers, transactionRunner, Clock.systemUTC());
    }

    /** The first two lookups return only after both have been made; later lookups do not wait. */
    private static final class BothLookUpTheKeyBeforeAnySaves extends ForwardingTransferRepository {
        private final CyclicBarrier bothLookedUp = new CyclicBarrier(2);
        private final AtomicInteger lookups = new AtomicInteger();

        BothLookUpTheKeyBeforeAnySaves(TransferRepository delegate) {
            super(delegate);
        }

        @Override
        public Optional<Transfer> findByIdempotencyKey(UUID sourceAccountId, UUID idempotencyKey) {
            Optional<Transfer> found = super.findByIdempotencyKey(sourceAccountId, idempotencyKey);
            if (lookups.incrementAndGet() <= 2) {
                await(bothLookedUp);
            }
            return found;
        }
    }

    private static <T> CompletableFuture<T> async(Supplier<T> work) {
        CompletableFuture<T> result = new CompletableFuture<>();
        Thread.ofPlatform().daemon().start(() -> {
            try {
                result.complete(work.get());
            } catch (Throwable e) {
                result.completeExceptionally(e);
            }
        });
        return result;
    }

    /** Waits for the end and returns the exception, or null on success. */
    private static Throwable failureOf(CompletableFuture<?> future) throws Exception {
        return future.handle((result, failure) -> failure).get(WAIT_SECONDS, TimeUnit.SECONDS);
    }

    private void awaitASessionWaitingForALock() {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(WAIT_SECONDS);
        while (jdbc.sql("""
                        SELECT count(*) FROM pg_stat_activity
                        WHERE datname = current_database() AND wait_event_type = 'Lock'""")
                .query(Integer.class).single() == 0) {
            assertThat(System.nanoTime()).as("no session waited for a lock").isLessThan(deadline);
            sleep(10);
        }
    }

    private static void await(CountDownLatch latch) {
        try {
            if (!latch.await(WAIT_SECONDS, TimeUnit.SECONDS)) {
                throw new IllegalStateException("the other thread did not get there");
            }
        } catch (InterruptedException e) {
            throw new IllegalStateException(e);
        }
    }

    private static void await(CyclicBarrier barrier) {
        try {
            barrier.await(WAIT_SECONDS, TimeUnit.SECONDS);
        } catch (Exception e) {
            throw new IllegalStateException("the other thread did not get there", e);
        }
    }

    private static void sleep(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException e) {
            throw new IllegalStateException(e);
        }
    }

    private static void assertOptimisticLockingConflict(Throwable failure) {
        assertThat(failure)
                .isInstanceOf(ConcurrencyConflictException.class)
                .hasCauseInstanceOf(OptimisticLockingFailureException.class);
    }

    private void assertNothingChanged() {
        assertAccounts("100.00", "100.00", 1);
        assertThat(storedTransferIds()).isEmpty();
    }

    private void assertAccounts(String balanceA, String balanceB, long version) {
        assertThat(balance(a)).as("balance of a").isEqualByComparingTo(balanceA);
        assertThat(balance(b)).as("balance of b").isEqualByComparingTo(balanceB);
        assertThat(version(a)).as("version of a").isEqualTo(version);
        assertThat(version(b)).as("version of b").isEqualTo(version);
    }

    private BigDecimal balance(Account account) {
        return jdbc.sql("SELECT balance_amount FROM account WHERE id = ?").param(account.id())
                .query(BigDecimal.class).single();
    }

    private long version(Account account) {
        return jdbc.sql("SELECT version FROM account WHERE id = ?").param(account.id()).query(Long.class).single();
    }

    private List<UUID> storedTransferIds() {
        return jdbc.sql("SELECT id FROM transfer WHERE source_account_id IN (?, ?)").params(a.id(), b.id())
                .query(UUID.class).list();
    }

    private static Money eur(String amount) {
        return Money.of(new BigDecimal(amount), Currency.getInstance("EUR"));
    }
}
