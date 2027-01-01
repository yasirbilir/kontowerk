package de.kontower.kontower.identity.infrastructure.persistence;

import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

/**
 * Spring Data JPA repository for {@link UserJpaEntity}, used only by {@link JpaUserRepositoryAdapter}.
 * Exists only in the {@code postgres} profile.
 */
interface SpringDataUserRepository extends JpaRepository<UserJpaEntity, UUID> {

    Optional<UserJpaEntity> findByEmail(String email);
}
