package de.kontower.kontower.account.infrastructure.persistence;

import de.kontower.kontower.account.application.DepositRepository;
import de.kontower.kontower.account.domain.Deposit;
import de.kontower.kontower.shared.application.ConcurrencyConflictException;
import de.kontower.kontower.shared.persistence.ConstraintViolations;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.springframework.dao.DataIntegrityViolationException;

/**
 * PostgreSQL implementation of the {@link DepositRepository} port.
 * <p>
 * Like {@link JpaTransferRepositoryAdapter}, it opens no transaction itself and flushes in
 * {@link #save}, so that constraint violations surface there. A used idempotency key becomes a
 * {@link ConcurrencyConflictException}; every other violation is passed on unchanged.
 */
public class JpaDepositRepositoryAdapter implements DepositRepository {

    /** Name of the unique constraint in {@code V7__create_deposit_table.sql}. */
    static final String IDEMPOTENCY_UNIQUE_CONSTRAINT = "uk_deposit_idempotency";

    private final SpringDataDepositRepository repository;
    private final DepositJpaMapper mapper;

    JpaDepositRepositoryAdapter(SpringDataDepositRepository repository, DepositJpaMapper mapper) {
        this.repository = Objects.requireNonNull(repository, "repository must not be null");
        this.mapper = Objects.requireNonNull(mapper, "mapper must not be null");
    }

    @Override
    public void save(Deposit deposit) {
        DepositJpaEntity row = mapper.toEntity(deposit);
        try {
            repository.saveAndFlush(row);
        } catch (DataIntegrityViolationException e) {
            if (ConstraintViolations.violates(e, IDEMPOTENCY_UNIQUE_CONSTRAINT)) {
                throw new ConcurrencyConflictException(e);
            }
            throw e;
        }
    }

    @Override
    public Optional<Deposit> findByIdempotencyKey(UUID accountId, UUID idempotencyKey) {
        Objects.requireNonNull(accountId, "accountId must not be null");
        Objects.requireNonNull(idempotencyKey, "idempotencyKey must not be null");
        return repository.findByAccountIdAndIdempotencyKey(accountId, idempotencyKey).map(mapper::toDomain);
    }
}
