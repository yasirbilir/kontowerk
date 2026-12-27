package de.kontower.kontower.account.infrastructure.persistence;

import de.kontower.kontower.account.application.ConcurrencyConflictException;
import de.kontower.kontower.account.application.TransferRepository;
import de.kontower.kontower.account.domain.Transfer;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * In-memory {@link TransferRepository} for development and tests. Not durable.
 * <p>
 * The map key plays the role of the unique constraint in PostgreSQL: one transfer per source
 * account and idempotency key. Transfers are immutable, so they need no copies.
 */
public class InMemoryTransferRepository implements TransferRepository, InMemoryStore {

    private final Map<RequestKey, Transfer> transfers = new HashMap<>();

    @Override
    public synchronized void save(Transfer transfer) {
        Objects.requireNonNull(transfer, "transfer must not be null");
        RequestKey key = new RequestKey(transfer.sourceAccountId(), transfer.idempotencyKey());
        if (transfers.putIfAbsent(key, transfer) != null) {
            throw new ConcurrencyConflictException(
                    new IllegalStateException("the idempotency key was already used by this source account"));
        }
    }

    @Override
    public synchronized Optional<Transfer> findByIdempotencyKey(UUID sourceAccountId, UUID idempotencyKey) {
        return Optional.ofNullable(transfers.get(new RequestKey(sourceAccountId, idempotencyKey)));
    }

    @Override
    public synchronized Runnable snapshot() {
        Map<RequestKey, Transfer> saved = Map.copyOf(transfers);
        return () -> restore(saved);
    }

    private synchronized void restore(Map<RequestKey, Transfer> saved) {
        transfers.clear();
        transfers.putAll(saved);
    }

    private record RequestKey(UUID sourceAccountId, UUID idempotencyKey) {
        private RequestKey {
            Objects.requireNonNull(sourceAccountId, "sourceAccountId must not be null");
            Objects.requireNonNull(idempotencyKey, "idempotencyKey must not be null");
        }
    }
}
