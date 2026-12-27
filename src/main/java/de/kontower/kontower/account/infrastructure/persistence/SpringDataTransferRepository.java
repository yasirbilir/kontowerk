package de.kontower.kontower.account.infrastructure.persistence;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

/**
 * Spring Data JPA repository for {@link TransferJpaEntity}, used only by
 * {@link JpaTransferRepositoryAdapter}.
 */
interface SpringDataTransferRepository extends JpaRepository<TransferJpaEntity, UUID> {

    /** At most one row: both columns together are unique ({@code uk_transfer_idempotency}). */
    Optional<TransferJpaEntity> findBySourceAccountIdAndIdempotencyKey(UUID sourceAccountId, UUID idempotencyKey);

    /**
     * Outgoing and incoming transfers, newest first. The id only makes the order unambiguous when
     * two times are equal, so that pages never overlap.
     */
    @Query("""
            SELECT t FROM TransferJpaEntity t
            WHERE t.sourceAccountId = ?1 OR t.targetAccountId = ?1
            ORDER BY t.executedAt DESC, t.id DESC""")
    List<TransferJpaEntity> findHistory(UUID accountId, Pageable page);
}
