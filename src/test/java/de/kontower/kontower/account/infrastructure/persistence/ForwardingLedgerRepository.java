package de.kontower.kontower.account.infrastructure.persistence;

import de.kontower.kontower.account.application.LedgerRepository;
import de.kontower.kontower.account.domain.LedgerTransaction;
import java.util.Optional;
import java.util.UUID;

/** Test helper: passes every call on to a real repository; tests override single methods. */
class ForwardingLedgerRepository implements LedgerRepository {

    private final LedgerRepository delegate;

    ForwardingLedgerRepository(LedgerRepository delegate) {
        this.delegate = delegate;
    }

    @Override
    public void save(LedgerTransaction transaction) {
        delegate.save(transaction);
    }

    @Override
    public Optional<LedgerTransaction> findById(UUID id) {
        return delegate.findById(id);
    }
}
