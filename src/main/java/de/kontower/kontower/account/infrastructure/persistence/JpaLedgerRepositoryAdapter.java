package de.kontower.kontower.account.infrastructure.persistence;

import de.kontower.kontower.account.application.LedgerRepository;
import de.kontower.kontower.account.domain.LedgerTransaction;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * PostgreSQL implementation of the {@link LedgerRepository} port.
 * <p>
 * Like {@link JpaTransferRepositoryAdapter}, it opens no transaction itself and flushes in
 * {@link #save}, so that constraint violations surface there. Only the rules about all entries together
 * (number, currency, balance) are checked by the database at commit.
 */
public class JpaLedgerRepositoryAdapter implements LedgerRepository {

    private final SpringDataLedgerRepository repository;
    private final LedgerJpaMapper mapper;

    JpaLedgerRepositoryAdapter(SpringDataLedgerRepository repository, LedgerJpaMapper mapper) {
        this.repository = Objects.requireNonNull(repository, "repository must not be null");
        this.mapper = Objects.requireNonNull(mapper, "mapper must not be null");
    }

    @Override
    public void save(LedgerTransaction transaction) {
        repository.saveAndFlush(mapper.toEntity(transaction));
    }

    @Override
    public Optional<LedgerTransaction> findById(UUID id) {
        Objects.requireNonNull(id, "id must not be null");
        return repository.findById(id).map(mapper::toDomain);
    }
}
