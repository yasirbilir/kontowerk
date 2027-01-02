package de.kontower.kontower.account.application;

import de.kontower.kontower.account.domain.Deposit;
import de.kontower.kontower.shared.application.ConcurrencyConflictException;
import java.util.Optional;
import java.util.UUID;

/**
 * Port for storing completed deposits. Implemented by an adapter in the infrastructure layer.
 * Deposits are only ever added, never changed or removed.
 */
public interface DepositRepository {

    /**
     * Adds a new deposit.
     *
     * @throws ConcurrencyConflictException if the account already has a deposit with the same
     *                                      idempotency key; the surrounding transaction must be
     *                                      rolled back
     */
    void save(Deposit deposit);

    /**
     * Returns the deposit that was made into {@code accountId} with {@code idempotencyKey}, or an empty
     * {@code Optional}. Never returns a deposit into another account.
     */
    Optional<Deposit> findByIdempotencyKey(UUID accountId, UUID idempotencyKey);
}
