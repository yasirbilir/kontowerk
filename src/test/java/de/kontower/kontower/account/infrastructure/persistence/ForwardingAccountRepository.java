package de.kontower.kontower.account.infrastructure.persistence;

import de.kontower.kontower.account.application.AccountRepository;
import de.kontower.kontower.account.domain.Account;
import de.kontower.kontower.account.domain.Iban;
import java.util.Optional;
import java.util.UUID;

/** Test helper: passes every call on to a real repository; tests override single methods. */
class ForwardingAccountRepository implements AccountRepository {

    private final AccountRepository delegate;

    ForwardingAccountRepository(AccountRepository delegate) {
        this.delegate = delegate;
    }

    @Override
    public void save(Account account) {
        delegate.save(account);
    }

    @Override
    public boolean existsByIban(Iban iban) {
        return delegate.existsByIban(iban);
    }

    @Override
    public Optional<Account> findById(UUID id) {
        return delegate.findById(id);
    }

    @Override
    public Optional<Account> findByIban(Iban iban) {
        return delegate.findByIban(iban);
    }
}
