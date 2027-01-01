package de.kontower.kontower.customer.infrastructure.persistence;

import de.kontower.kontower.customer.application.CustomerNumberGenerator;
import de.kontower.kontower.customer.application.CustomerRepository;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.simple.JdbcClient;

/**
 * PostgreSQL persistence for the customer module, active only in the {@code postgres} profile. It
 * replaces the in-memory beans of {@code config.CustomerConfiguration}, which have the same names.
 * It lives in this package so that the persistence classes can stay package-private.
 */
@Configuration(proxyBeanMethods = false)
@Profile("postgres")
class CustomerPostgresConfiguration {

    @Bean
    CustomerRepository customerRepository(SpringDataCustomerRepository springDataCustomerRepository) {
        return new JpaCustomerRepositoryAdapter(springDataCustomerRepository, new CustomerJpaMapper());
    }

    @Bean
    CustomerNumberGenerator customerNumberGenerator(JdbcClient jdbcClient) {
        return new JdbcCustomerNumberGenerator(jdbcClient);
    }
}
