package de.kontower.kontower.account.infrastructure.persistence;

import de.kontower.kontower.account.application.TransferRepository;
import de.kontower.kontower.account.domain.Transfer;
import de.kontower.kontower.shared.application.ConcurrencyConflictException;
import de.kontower.kontower.shared.persistence.ConstraintViolations;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.PageRequest;

/**
 * PostgreSQL implementation of the {@link TransferRepository} port.
 * <p>
 * Like {@link JpaAccountRepositoryAdapter}, it opens no transaction itself and flushes in
 * {@link #save}, so that constraint violations surface there. A used idempotency key becomes a
 * {@link ConcurrencyConflictException}; every other violation is passed on unchanged.
 */
public class JpaTransferRepositoryAdapter implements TransferRepository {

    /** Name of the unique constraint in {@code V3__create_transfer_table.sql}. */
    static final String IDEMPOTENCY_UNIQUE_CONSTRAINT = "uk_transfer_idempotency";

    private final SpringDataTransferRepository repository;
    private final TransferJpaMapper mapper;

    JpaTransferRepositoryAdapter(SpringDataTransferRepository repository, TransferJpaMapper mapper) {
        this.repository = Objects.requireNonNull(repository, "repository must not be null");
        this.mapper = Objects.requireNonNull(mapper, "mapper must not be null");
    }

    @Override
    public void save(Transfer transfer) {
        TransferJpaEntity row = mapper.toEntity(transfer);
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
    public Optional<Transfer> findByIdempotencyKey(UUID sourceAccountId, UUID idempotencyKey) {
        Objects.requireNonNull(sourceAccountId, "sourceAccountId must not be null");
        Objects.requireNonNull(idempotencyKey, "idempotencyKey must not be null");
        return repository.findBySourceAccountIdAndIdempotencyKey(sourceAccountId, idempotencyKey)
                .map(mapper::toDomain);
    }

    @Override
    public List<Transfer> findByAccountId(UUID accountId, int page, int size) {
        Objects.requireNonNull(accountId, "accountId must not be null");
        return repository.findHistory(accountId, PageRequest.of(page, size)).stream()
                .map(mapper::toDomain)
                .toList();
    }
}
