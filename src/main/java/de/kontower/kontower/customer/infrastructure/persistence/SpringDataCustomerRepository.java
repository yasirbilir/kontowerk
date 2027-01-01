package de.kontower.kontower.customer.infrastructure.persistence;

import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

/**
 * Spring Data JPA repository for {@link CustomerJpaEntity}, used only by
 * {@link JpaCustomerRepositoryAdapter}. Exists only in the {@code postgres} profile.
 */
interface SpringDataCustomerRepository extends JpaRepository<CustomerJpaEntity, UUID> {
}
