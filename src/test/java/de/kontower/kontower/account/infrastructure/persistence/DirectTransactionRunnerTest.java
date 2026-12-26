package de.kontower.kontower.account.infrastructure.persistence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.kontower.kontower.account.application.DepositService;
import de.kontower.kontower.account.application.TransactionRunner;
import de.kontower.kontower.account.domain.Account;
import de.kontower.kontower.account.domain.AccountStatus;
import de.kontower.kontower.account.domain.Iban;
import de.kontower.kontower.account.domain.Money;
import java.math.BigDecimal;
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
 * Concurrency behaviour of {@link DirectTransactionRunner}. The test thread is the first thread;
 * it starts the second one while its own work is still running.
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

    /** The real use case: the in-memory repository hands the same account object to both threads. */
    @Test
    void parallelDepositsFromTwoThreadsAreAllCounted() throws Exception {
        int depositsPerThread = 50_000;
        InMemoryAccountRepository repository = new InMemoryAccountRepository();
        Account account = new Account(UUID.randomUUID(), UUID.randomUUID(), Iban.of("DE89370400440532013000"),
                Money.of(BigDecimal.ZERO, EUR), AccountStatus.ACTIVE);
        repository.save(account);
        DepositService service = new DepositService(repository, runner);
        Runnable deposits = () -> {
            for (int i = 0; i < depositsPerThread; i++) {
                service.deposit(account.id(), Money.of(BigDecimal.ONE, EUR));
            }
        };

        Thread first = new Thread(deposits);
        Thread second = new Thread(deposits);
        first.start();
        second.start();
        first.join();
        second.join();

        assertThat(account.balance().amount()).isEqualByComparingTo(BigDecimal.valueOf(2L * depositsPerThread));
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
