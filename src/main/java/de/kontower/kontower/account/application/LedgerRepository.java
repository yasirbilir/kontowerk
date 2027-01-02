package de.kontower.kontower.account.application;

import de.kontower.kontower.account.domain.LedgerTransaction;
import java.util.Optional;
import java.util.UUID;

/**
 * Port for storing ledger transactions with their entries. Implemented by an adapter in the
 * infrastructure layer. Ledger transactions are only ever added, never changed or removed.
 */
public interface LedgerRepository {

    /** Adds a new ledger transaction. Each transfer and each deposit can be stored only once. */
    void save(LedgerTransaction transaction);

    /** Returns the ledger transaction with all its entries in their original order, if it exists. */
    Optional<LedgerTransaction> findById(UUID id);
}
