package de.kontower.kontower.account.infrastructure.persistence;

import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

/**
 * Spring Data JPA repository for {@link TransferJpaEntity}, used only by
 * {@link JpaTransferRepositoryAdapter}.
 */
interface SpringDataTransferRepository extends JpaRepository<TransferJpaEntity, UUID> {

    /** At most one row: both columns together are unique ({@code uk_transfer_idempotency}). */
    Optional<TransferJpaEntity> findBySourceAccountIdAndIdempotencyKey(UUID sourceAccountId, UUID idempotencyKey);
}
