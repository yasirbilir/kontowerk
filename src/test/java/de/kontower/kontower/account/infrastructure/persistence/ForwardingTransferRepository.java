package de.kontower.kontower.account.infrastructure.persistence;

import de.kontower.kontower.account.application.TransferRepository;
import de.kontower.kontower.account.domain.Transfer;
import java.util.Optional;
import java.util.UUID;

/** Test helper: passes every call on to a real repository; tests override single methods. */
class ForwardingTransferRepository implements TransferRepository {

    private final TransferRepository delegate;

    ForwardingTransferRepository(TransferRepository delegate) {
        this.delegate = delegate;
    }

    @Override
    public void save(Transfer transfer) {
        delegate.save(transfer);
    }

    @Override
    public Optional<Transfer> findByIdempotencyKey(UUID sourceAccountId, UUID idempotencyKey) {
        return delegate.findByIdempotencyKey(sourceAccountId, idempotencyKey);
    }
}
