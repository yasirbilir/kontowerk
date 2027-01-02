package de.kontower.kontower.account.infrastructure.persistence;

import de.kontower.kontower.account.application.LedgerRepository;
import de.kontower.kontower.account.domain.LedgerTransaction;
import de.kontower.kontower.shared.persistence.InMemoryStore;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * In-memory {@link LedgerRepository} for development and tests. Not durable.
 * <p>
 * Like the unique constraints in PostgreSQL, it rejects a used id and a transfer or deposit that is
 * already posted. This is an error in the program and not a conflict that a client could solve by
 * trying again, so it is not reported as one. Foreign keys are not checked. Ledger transactions are
 * immutable, so they need no copies.
 */
public class InMemoryLedgerRepository implements LedgerRepository, InMemoryStore {

    private final Map<UUID, LedgerTransaction> transactions = new HashMap<>();
    private final Set<Source> postedSources = new HashSet<>();

    @Override
    public synchronized void save(LedgerTransaction transaction) {
        Objects.requireNonNull(transaction, "transaction must not be null");
        Source source = new Source(transaction.transferId(), transaction.depositId());
        if (transactions.containsKey(transaction.id())) {
            throw new IllegalStateException("ledger transaction " + transaction.id() + " is already stored");
        }
        if (postedSources.contains(source)) {
            throw new IllegalStateException("the transfer or deposit is already posted: " + source);
        }
        transactions.put(transaction.id(), transaction);
        if (source.exists()) {
            postedSources.add(source);
        }
    }

    @Override
    public synchronized Optional<LedgerTransaction> findById(UUID id) {
        Objects.requireNonNull(id, "id must not be null");
        return Optional.ofNullable(transactions.get(id));
    }

    @Override
    public synchronized Runnable snapshot() {
        Map<UUID, LedgerTransaction> savedTransactions = Map.copyOf(transactions);
        Set<Source> savedSources = Set.copyOf(postedSources);
        return () -> restore(savedTransactions, savedSources);
    }

    private synchronized void restore(Map<UUID, LedgerTransaction> savedTransactions, Set<Source> savedSources) {
        transactions.clear();
        transactions.putAll(savedTransactions);
        postedSources.clear();
        postedSources.addAll(savedSources);
    }

    /** What a ledger transaction was made for. An opening balance has neither id. */
    private record Source(UUID transferId, UUID depositId) {
        private boolean exists() {
            return transferId != null || depositId != null;
        }
    }
}
