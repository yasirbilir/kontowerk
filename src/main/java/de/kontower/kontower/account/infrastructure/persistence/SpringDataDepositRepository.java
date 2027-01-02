package de.kontower.kontower.account.infrastructure.persistence;

import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

/**
 * Spring Data JPA repository for {@link DepositJpaEntity}, used only by
 * {@link JpaDepositRepositoryAdapter}.
 */
interface SpringDataDepositRepository extends JpaRepository<DepositJpaEntity, UUID> {

    /** At most one row: both columns together are unique ({@code uk_deposit_idempotency}). */
    Optional<DepositJpaEntity> findByAccountIdAndIdempotencyKey(UUID accountId, UUID idempotencyKey);
}
