package de.kontower.kontower.account.infrastructure.persistence;

import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

/**
 * Spring Data JPA repository for {@link LedgerTransactionJpaEntity}, used only by
 * {@link JpaLedgerRepositoryAdapter}.
 */
interface SpringDataLedgerRepository extends JpaRepository<LedgerTransactionJpaEntity, UUID> {
}
