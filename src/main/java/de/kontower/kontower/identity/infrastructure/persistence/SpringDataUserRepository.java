package de.kontower.kontower.identity.infrastructure.persistence;

import de.kontower.kontower.identity.domain.Role;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Spring Data JPA repository for {@link UserJpaEntity}, used only by {@link JpaUserRepositoryAdapter}.
 * Exists only in the {@code postgres} profile.
 */
interface SpringDataUserRepository extends JpaRepository<UserJpaEntity, UUID> {

    Optional<UserJpaEntity> findByEmail(String email);

    boolean existsByRole(Role role);

    /**
     * Waits for the PostgreSQL advisory lock of this application for creating the first employee. The
     * number has no meaning, it only has to be unique among the advisory locks of the database.
     * PostgreSQL releases the lock at the end of the transaction, so there must be one.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    @Query(value = "SELECT CAST(pg_advisory_xact_lock(5276340918) AS TEXT)", nativeQuery = true)
    String lockFirstEmployee();
}
