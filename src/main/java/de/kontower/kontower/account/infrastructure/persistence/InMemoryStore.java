package de.kontower.kontower.account.infrastructure.persistence;

/**
 * In-memory state that {@link DirectTransactionRunner} can roll back. Used only by the in-memory
 * profile; PostgreSQL has real transactions.
 */
public interface InMemoryStore {

    /** Remembers the current state and returns an action that restores it. */
    Runnable snapshot();
}
