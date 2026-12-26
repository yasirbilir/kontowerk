package de.kontower.kontower.account.infrastructure.persistence;

import de.kontower.kontower.account.application.TransactionRunner;
import java.util.Objects;
import java.util.function.Supplier;

/**
 * {@link TransactionRunner} for the in-memory profile: runs the work directly.
 * <p>
 * There is no database transaction to open, so there is no rollback: {@code InMemoryAccountRepository}
 * applies every save immediately, and a change made before a later step fails stays in place.
 * <p>
 * Work runs one at a time: both methods are {@code synchronized} on this instance, so concurrent
 * use cases cannot overwrite each other's changes. This only protects callers that share the same
 * instance; the application has exactly one. Nested calls are allowed, because a thread can
 * acquire a lock it already holds.
 */
public class DirectTransactionRunner implements TransactionRunner {

    @Override
    public synchronized <T> T inTransaction(Supplier<T> work) {
        return Objects.requireNonNull(work, "work must not be null").get();
    }

    @Override
    public synchronized <T> T inReadOnlyTransaction(Supplier<T> work) {
        return Objects.requireNonNull(work, "work must not be null").get();
    }
}
