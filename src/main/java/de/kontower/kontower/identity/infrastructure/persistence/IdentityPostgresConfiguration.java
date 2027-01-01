package de.kontower.kontower.identity.infrastructure.persistence;

import de.kontower.kontower.identity.application.UserRepository;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;

/**
 * PostgreSQL persistence for the identity module, active only in the {@code postgres} profile. It
 * replaces the in-memory bean of {@code config.IdentityConfiguration}, which has the same name.
 * It lives in this package so that the persistence classes can stay package-private.
 */
@Configuration(proxyBeanMethods = false)
@Profile("postgres")
class IdentityPostgresConfiguration {

    @Bean
    UserRepository userRepository(SpringDataUserRepository springDataUserRepository) {
        return new JpaUserRepositoryAdapter(springDataUserRepository, new UserJpaMapper());
    }
}
