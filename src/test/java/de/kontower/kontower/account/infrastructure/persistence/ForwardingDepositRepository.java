package de.kontower.kontower.account.infrastructure.persistence;

import de.kontower.kontower.account.application.DepositRepository;
import de.kontower.kontower.account.domain.Deposit;
import java.util.Optional;
import java.util.UUID;

/** Test helper: passes every call on to a real repository; tests override single methods. */
class ForwardingDepositRepository implements DepositRepository {

    private final DepositRepository delegate;

    ForwardingDepositRepository(DepositRepository delegate) {
        this.delegate = delegate;
    }

    @Override
    public void save(Deposit deposit) {
        delegate.save(deposit);
    }

    @Override
    public Optional<Deposit> findByIdempotencyKey(UUID accountId, UUID idempotencyKey) {
        return delegate.findByIdempotencyKey(accountId, idempotencyKey);
    }
}
