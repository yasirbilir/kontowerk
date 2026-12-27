package de.kontower.kontower.account.infrastructure.persistence;

import de.kontower.kontower.account.application.TransactionRunner;
import java.util.List;
import java.util.Objects;
import java.util.function.Supplier;

/**
 * {@link TransactionRunner} for the in-memory profile: runs the work directly, one call at a time,
 * and undoes its changes if it fails.
 * <p>
 * <b>Rollback:</b> the outermost read-write call takes a snapshot of every {@link InMemoryStore}
 * before the work starts. If the work throws anything, all stores are restored and the same
 * exception is thrown again. Only the given stores are covered; account numbers, for example, are
 * not given back, just like values of a PostgreSQL sequence.
 * <p>
 * <b>Nested calls</b> join the outer call. If the outer work catches the exception of an inner
 * read-write call and finishes normally, nothing is undone. Spring would roll back the whole
 * transaction in that case, so use cases must not rely on it.
 * <p>
 * <b>Locking:</b> both methods are {@code synchronized} on this instance, so concurrent use cases
 * cannot overwrite each other's changes or see changes that are rolled back later. This only
 * protects callers that share the same instance; the application has exactly one.
 */
public class DirectTransactionRunner implements TransactionRunner {

    private final List<InMemoryStore> stores;
    /** Whether a read-write call is running. Guarded by the lock on this instance. */
    private boolean readWriteActive;

    /** @param stores everything that is restored when a read-write call fails */
    public DirectTransactionRunner(InMemoryStore... stores) {
        this.stores = List.of(stores);
    }

    @Override
    public synchronized <T> T inTransaction(Supplier<T> work) {
        Objects.requireNonNull(work, "work must not be null");
        if (readWriteActive) {
            return work.get(); // nested: the outermost call restores the stores if necessary
        }

        List<Runnable> restoreActions = stores.stream().map(InMemoryStore::snapshot).toList();
        readWriteActive = true;
        try {
            return work.get();
        } catch (Throwable failure) {
            restoreActions.forEach(Runnable::run);
            throw failure;
        } finally {
            readWriteActive = false;
        }
    }

    @Override
    public synchronized <T> T inReadOnlyTransaction(Supplier<T> work) {
        return Objects.requireNonNull(work, "work must not be null").get();
    }
}
