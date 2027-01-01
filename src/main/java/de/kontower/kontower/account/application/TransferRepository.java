package de.kontower.kontower.account.application;

import de.kontower.kontower.account.domain.Transfer;
import de.kontower.kontower.shared.application.ConcurrencyConflictException;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Port for storing completed transfers. Implemented by an adapter in the infrastructure layer.
 * Transfers are only ever added, never changed or removed.
 */
public interface TransferRepository {

    /**
     * Adds a new transfer.
     *
     * @throws ConcurrencyConflictException if the source account already has a transfer with the
     *                                      same idempotency key; the surrounding transaction must
     *                                      be rolled back
     */
    void save(Transfer transfer);

    /**
     * Returns the transfer that {@code sourceAccountId} made with {@code idempotencyKey}, or an
     * empty {@code Optional}. Looks only at transfers, not at accounts, and never returns a
     * transfer of another source account.
     */
    Optional<Transfer> findByIdempotencyKey(UUID sourceAccountId, UUID idempotencyKey);

    /**
     * Returns one page of the account's outgoing and incoming transfers, newest first. An account
     * without transfers, or a page after the last one, gives an empty list.
     *
     * @param page page number, starting at 0
     * @param size maximum number of transfers per page, at least 1
     */
    List<Transfer> findByAccountId(UUID accountId, int page, int size);
}
