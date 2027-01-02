package de.kontower.kontower.account.infrastructure.persistence;

import de.kontower.kontower.account.application.DepositRepository;
import de.kontower.kontower.account.domain.Deposit;
import de.kontower.kontower.shared.application.ConcurrencyConflictException;
import de.kontower.kontower.shared.persistence.InMemoryStore;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * In-memory {@link DepositRepository} for development and tests. Not durable.
 * <p>
 * The map key plays the role of the unique constraint in PostgreSQL: one deposit per account and
 * idempotency key. Deposits are immutable, so they need no copies.
 */
public class InMemoryDepositRepository implements DepositRepository, InMemoryStore {

    private final Map<RequestKey, Deposit> deposits = new HashMap<>();

    @Override
    public synchronized void save(Deposit deposit) {
        Objects.requireNonNull(deposit, "deposit must not be null");
        RequestKey key = new RequestKey(deposit.accountId(), deposit.idempotencyKey());
        if (deposits.putIfAbsent(key, deposit) != null) {
            throw new ConcurrencyConflictException(
                    new IllegalStateException("the idempotency key was already used for this account"));
        }
    }

    @Override
    public synchronized Optional<Deposit> findByIdempotencyKey(UUID accountId, UUID idempotencyKey) {
        return Optional.ofNullable(deposits.get(new RequestKey(accountId, idempotencyKey)));
    }

    @Override
    public synchronized Runnable snapshot() {
        Map<RequestKey, Deposit> saved = Map.copyOf(deposits);
        return () -> restore(saved);
    }

    private synchronized void restore(Map<RequestKey, Deposit> saved) {
        deposits.clear();
        deposits.putAll(saved);
    }

    private record RequestKey(UUID accountId, UUID idempotencyKey) {
        private RequestKey {
            Objects.requireNonNull(accountId, "accountId must not be null");
            Objects.requireNonNull(idempotencyKey, "idempotencyKey must not be null");
        }
    }
}
