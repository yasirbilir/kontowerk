package de.kontower.kontower.account.infrastructure.persistence;

import de.kontower.kontower.account.application.AccountRepository;
import de.kontower.kontower.account.domain.Account;
import de.kontower.kontower.account.domain.Iban;
import de.kontower.kontower.shared.persistence.InMemoryStore;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * Temporary in-memory {@link AccountRepository} for development and tests. Not durable.
 * <p>
 * Two maps are kept in sync: accounts by id (one entry per id, so duplicate ids are
 * impossible) and account ids by IBAN (fast uniqueness lookup, like a unique index).
 * All methods are {@code synchronized} so that both maps are always updated together.
 * Accounts are copied when they are saved and when they are read, so only {@link #save} changes
 * the stored state, as with the PostgreSQL adapter. A stored account object therefore never
 * changes, and copying the maps is enough for a {@link #snapshot}.
 */
public class InMemoryAccountRepository implements AccountRepository, InMemoryStore {

    private final Map<UUID, Account> accountsById = new HashMap<>();
    private final Map<Iban, UUID> accountIdsByIban = new HashMap<>();

    @Override
    public synchronized void save(Account account) {
        Objects.requireNonNull(account, "account must not be null");

        UUID ibanOwner = accountIdsByIban.get(account.iban());
        if (ibanOwner != null && !ibanOwner.equals(account.id())) {
            throw new IllegalStateException("IBAN is already assigned to another account: " + account.iban().value());
        }
        Account stored = accountsById.get(account.id());
        if (stored != null && !stored.iban().equals(account.iban())) {
            throw new IllegalStateException("account " + account.id() + " is already stored with a different IBAN");
        }

        accountsById.put(account.id(), copyOf(account));
        accountIdsByIban.put(account.iban(), account.id());
    }

    @Override
    public synchronized boolean existsByIban(Iban iban) {
        Objects.requireNonNull(iban, "iban must not be null");
        return accountIdsByIban.containsKey(iban);
    }

    @Override
    public synchronized Optional<Account> findById(UUID id) {
        Objects.requireNonNull(id, "id must not be null");
        return Optional.ofNullable(accountsById.get(id)).map(InMemoryAccountRepository::copyOf);
    }

    @Override
    public synchronized Optional<Account> findByIban(Iban iban) {
        Objects.requireNonNull(iban, "iban must not be null");
        return Optional.ofNullable(accountIdsByIban.get(iban)).flatMap(this::findById);
    }

    @Override
    public synchronized Runnable snapshot() {
        Map<UUID, Account> savedAccounts = Map.copyOf(accountsById);
        Map<Iban, UUID> savedIbans = Map.copyOf(accountIdsByIban);
        return () -> restore(savedAccounts, savedIbans);
    }

    private synchronized void restore(Map<UUID, Account> savedAccounts, Map<Iban, UUID> savedIbans) {
        accountsById.clear();
        accountsById.putAll(savedAccounts);
        accountIdsByIban.clear();
        accountIdsByIban.putAll(savedIbans);
    }

    private static Account copyOf(Account account) {
        return new Account(account.id(), account.customerId(), account.iban(), account.balance(), account.status());
    }

    /** Not part of the port; used to inspect stored state in tests. */
    synchronized int count() {
        return accountsById.size();
    }
}
