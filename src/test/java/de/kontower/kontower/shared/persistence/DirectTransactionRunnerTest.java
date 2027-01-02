package de.kontower.kontower.shared.persistence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.kontower.kontower.account.application.DepositService;
import de.kontower.kontower.account.domain.Account;
import de.kontower.kontower.account.domain.AccountStatus;
import de.kontower.kontower.account.domain.Iban;
import de.kontower.kontower.account.domain.Money;
import de.kontower.kontower.account.infrastructure.persistence.InMemoryAccountRepository;
import de.kontower.kontower.account.infrastructure.persistence.InMemoryDepositRepository;
import de.kontower.kontower.account.infrastructure.persistence.InMemoryLedgerRepository;
import de.kontower.kontower.shared.application.TransactionRunner;
import de.kontower.kontower.support.identity.TestCallers;
import java.math.BigDecimal;
import java.time.Clock;
import java.util.Currency;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/**
 * Concurrency and rollback behaviour of {@link DirectTransactionRunner}. In the concurrency tests
 * the test thread is the first thread; it starts the second one while its own work is still running.
 */
@Timeout(60)
class DirectTransactionRunnerTest {

    private static final Currency EUR = Currency.getInstance("EUR");
    private static final long JOIN_MILLIS = 10_000;

    private final DirectTransactionRunner runner = new DirectTransactionRunner();

    // --- lost updates ---

    /** Both threads add to a balance of 100, and the second one starts after the first has read it. */
    @Test
    void overlappingReadModifyWriteLosesNoUpdate() throws Exception {
        AtomicInteger balance = new AtomicInteger(100);
        Thread second = new Thread(() -> runner.inTransaction(() -> balance.addAndGet(30)));

        runner.inTransaction(() -> {
            int read = balance.get();
            second.start();
            awaitBlockedOrFinished(second);
            balance.set(read + 50);
            return null;
        });
        second.join(JOIN_MILLIS);

        assertThat(balance).hasValue(180);
    }

    /** The real use case with the in-memory repository. */
    @Test
    void parallelDepositsFromTwoThreadsAreAllCounted() throws Exception {
        int depositsPerThread = 50_000;
        InMemoryAccountRepository repository = new InMemoryAccountRepository();
        Account account = new Account(UUID.randomUUID(), UUID.randomUUID(), Iban.of("DE89370400440532013000"),
                Money.of(BigDecimal.ZERO, EUR), AccountStatus.ACTIVE);
        repository.save(account);
        DepositService service = new DepositService(
                repository, new InMemoryDepositRepository(), new InMemoryLedgerRepository(), runner, Clock.systemUTC());
        Runnable deposits = () -> {
            for (int i = 0; i < depositsPerThread; i++) {
                service.deposit(
                        TestCallers.employee(), account.id(), Money.of(BigDecimal.ONE, EUR), UUID.randomUUID());
            }
        };

        Thread first = new Thread(deposits);
        Thread second = new Thread(deposits);
        first.start();
        second.start();
        first.join();
        second.join();

        assertThat(repository.findById(account.id()).orElseThrow().balance().amount())
                .isEqualByComparingTo(BigDecimal.valueOf(2L * depositsPerThread));
    }

    // --- one lock for both kinds of transaction ---

    @ParameterizedTest(name = "first read-only: {0}, second read-only: {1}")
    @CsvSource({"false,false", "false,true", "true,false", "true,true"})
    void secondThreadCannotStartWhileTheFirstIsRunning(boolean firstReadOnly, boolean secondReadOnly) throws Exception {
        AtomicBoolean secondStarted = new AtomicBoolean();
        Thread second = new Thread(() -> run(runner, secondReadOnly, () -> {
            secondStarted.set(true);
            return null;
        }));

        boolean startedDuringFirst = run(runner, firstReadOnly, () -> {
            second.start();
            awaitBlockedOrFinished(second);
            return secondStarted.get();
        });
        second.join(JOIN_MILLIS);

        assertThat(startedDuringFirst).isFalse();
        assertThat(secondStarted).isTrue();
    }

    @Test
    void differentInstancesDoNotBlockEachOther() {
        DirectTransactionRunner other = new DirectTransactionRunner();
        AtomicBoolean secondFinished = new AtomicBoolean();
        Thread second = new Thread(() -> other.inTransaction(() -> {
            secondFinished.set(true);
            return null;
        }));

        boolean finishedDuringFirst = runner.inTransaction(() -> {
            second.start();
            join(second);
            return secondFinished.get();
        });

        assertThat(finishedDuringFirst).isTrue();
    }

    // --- the lock does not get in the way ---

    @Test
    void nestedCallsJoinTheOuterCall() {
        String result = runner.inTransaction(() -> runner.inReadOnlyTransaction(() -> runner.inTransaction(() -> "done")));

        assertThat(result).isEqualTo("done");
    }

    @Test
    void lockIsReleasedWhenTheWorkThrows() {
        RuntimeException failure = new RuntimeException("work failed");
        AtomicBoolean secondFinished = new AtomicBoolean();

        assertThatThrownBy(() -> runner.inTransaction(() -> {
            throw failure;
        })).isSameAs(failure);
        Thread second = new Thread(() -> runner.inTransaction(() -> {
            secondFinished.set(true);
            return null;
        }));
        second.start();
        join(second);

        assertThat(secondFinished).isTrue();
    }

    // --- rollback ---

    @Test
    void successfulWorkKeepsTheChangesOfAllStores() {
        ValueStore first = new ValueStore();
        ValueStore second = new ValueStore();

        String result = new DirectTransactionRunner(first, second).inTransaction(() -> {
            first.value = 1;
            second.value = 2;
            return "done";
        });

        assertThat(result).isEqualTo("done");
        assertThat(first.value).isEqualTo(1);
        assertThat(second.value).isEqualTo(2);
    }

    @Test
    void runtimeExceptionRestoresAllStoresAndIsRethrown() {
        assertRestoredAndRethrown(new IllegalStateException("work failed"));
    }

    @Test
    void errorRestoresAllStoresAndIsRethrown() {
        assertRestoredAndRethrown(new AssertionError("work failed"));
    }

    private static void assertRestoredAndRethrown(Throwable failure) {
        ValueStore first = new ValueStore();
        ValueStore second = new ValueStore();
        TransactionRunner runner = new DirectTransactionRunner(first, second);

        assertThatThrownBy(() -> runner.inTransaction(() -> {
            first.value = 1;
            second.value = 2;
            return fail(failure);
        })).isSameAs(failure);

        assertThat(first.value).isZero();
        assertThat(second.value).isZero();
    }

    @Test
    void outerFailureAlsoUndoesASuccessfulInnerCall() {
        ValueStore store = new ValueStore();
        TransactionRunner runner = new DirectTransactionRunner(store);

        assertThatThrownBy(() -> runner.inTransaction(() -> {
            runner.inTransaction(() -> store.value = 1);
            return fail(new IllegalStateException("outer failed"));
        })).hasMessage("outer failed");

        assertThat(store.value).isZero();
    }

    @Test
    void innerFailureThatReachesTheOuterCallUndoesEverything() {
        ValueStore store = new ValueStore();
        TransactionRunner runner = new DirectTransactionRunner(store);

        assertThatThrownBy(() -> runner.inTransaction(() -> {
            store.value = 1;
            return runner.inTransaction(() -> {
                store.value = 2;
                return fail(new IllegalStateException("inner failed"));
            });
        })).hasMessage("inner failed");

        assertThat(store.value).isZero();
    }

    /** Documented difference to Spring, which would roll back the whole transaction here. */
    @Test
    void innerFailureCaughtByTheOuterWorkUndoesNothing() {
        ValueStore store = new ValueStore();
        TransactionRunner runner = new DirectTransactionRunner(store);

        runner.inTransaction(() -> {
            assertThatThrownBy(() -> runner.inTransaction(() -> {
                store.value = 1;
                return fail(new IllegalStateException("inner failed"));
            })).hasMessage("inner failed");
            return null;
        });

        assertThat(store.value).isEqualTo(1);
    }

    @Test
    void readWriteCallInsideAReadOnlyCallIsUndoneOnItsOwn() {
        ValueStore store = new ValueStore();
        TransactionRunner runner = new DirectTransactionRunner(store);

        int seenAfterFailure = runner.inReadOnlyTransaction(() -> {
            assertThatThrownBy(() -> runner.inTransaction(() -> {
                store.value = 1;
                return fail(new IllegalStateException("inner failed"));
            })).hasMessage("inner failed");
            return store.value;
        });

        assertThat(seenAfterFailure).isZero();
    }

    @Test
    void onlyTheOutermostReadWriteCallTakesASnapshot() {
        ValueStore store = new ValueStore();
        TransactionRunner runner = new DirectTransactionRunner(store);

        runner.inReadOnlyTransaction(() -> "read");
        assertThat(store.snapshots).isZero();

        runner.inTransaction(() -> runner.inTransaction(() -> "written"));
        assertThat(store.snapshots).isEqualTo(1);
    }

    /** A failure must leave nothing behind that changes how the next call behaves. */
    @Test
    void callsAfterAFailureStartFromTheRestoredState() {
        ValueStore store = new ValueStore();
        TransactionRunner runner = new DirectTransactionRunner(store);
        Supplier<Integer> failing = () -> {
            store.value += 10;
            return fail(new IllegalStateException("work failed"));
        };

        assertThatThrownBy(() -> runner.inTransaction(failing)).hasMessage("work failed");
        runner.inTransaction(() -> store.value += 1);
        assertThatThrownBy(() -> runner.inTransaction(failing)).hasMessage("work failed");

        assertThat(store.value).isEqualTo(1);
    }

    /** The case a transfer depends on: both accounts are already saved when a later step fails. */
    @Test
    void failureAfterSavingTwoAccountsRestoresBoth() {
        InMemoryAccountRepository repository = new InMemoryAccountRepository();
        TransactionRunner runner = new DirectTransactionRunner(repository);
        UUID sourceId = savedAccount(repository, "DE66100200300010000001");
        UUID targetId = savedAccount(repository, "DE39100200300010000002");

        assertThatThrownBy(() -> runner.inTransaction(() -> {
            Account source = repository.findById(sourceId).orElseThrow();
            Account target = repository.findById(targetId).orElseThrow();
            source.transferTo(target, Money.of(BigDecimal.TEN, EUR));
            repository.save(source);
            repository.save(target);
            return fail(new IllegalStateException("storing the transfer failed"));
        })).hasMessage("storing the transfer failed");

        assertThat(repository.findById(sourceId).orElseThrow().balance().amount()).isEqualByComparingTo("100");
        assertThat(repository.findById(targetId).orElseThrow().balance().amount()).isEqualByComparingTo("100");
    }

    /** The lock is held until the old state is back, so nobody can read a half-finished change. */
    @Test
    void anotherThreadNeverSeesAChangeThatIsRolledBack() throws Exception {
        ValueStore store = new ValueStore();
        TransactionRunner runner = new DirectTransactionRunner(store);
        AtomicInteger seen = new AtomicInteger(-1);
        Thread reader = new Thread(() -> seen.set(runner.inReadOnlyTransaction(() -> store.value)));

        assertThatThrownBy(() -> runner.inTransaction(() -> {
            store.value = 1;
            reader.start();
            awaitBlockedOrFinished(reader);
            return fail(new IllegalStateException("work failed"));
        })).hasMessage("work failed");
        reader.join(JOIN_MILLIS);

        assertThat(seen).hasValue(0);
    }

    private static UUID savedAccount(InMemoryAccountRepository repository, String iban) {
        Account account = new Account(UUID.randomUUID(), UUID.randomUUID(), Iban.of(iban),
                Money.of(new BigDecimal("100.00"), EUR), AccountStatus.ACTIVE);
        repository.save(account);
        return account.id();
    }

    /** Throws the given unchecked exception or error; the return type only satisfies the compiler. */
    private static <T> T fail(Throwable failure) {
        if (failure instanceof Error error) {
            throw error;
        }
        throw (RuntimeException) failure;
    }

    /** Smallest possible store: one number, and how often it was asked for a snapshot. */
    private static final class ValueStore implements InMemoryStore {
        private int value;
        private int snapshots;

        @Override
        public Runnable snapshot() {
            snapshots++;
            int saved = value;
            return () -> value = saved;
        }
    }

    private static <T> T run(TransactionRunner runner, boolean readOnly, Supplier<T> work) {
        return readOnly ? runner.inReadOnlyTransaction(work) : runner.inTransaction(work);
    }

    /** Returns once the thread waits for the lock (synchronized) or has finished (no lock). */
    private static void awaitBlockedOrFinished(Thread thread) {
        while (thread.getState() != Thread.State.BLOCKED && thread.getState() != Thread.State.TERMINATED) {
            Thread.onSpinWait();
        }
    }

    private static void join(Thread thread) {
        try {
            thread.join(JOIN_MILLIS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }
}
