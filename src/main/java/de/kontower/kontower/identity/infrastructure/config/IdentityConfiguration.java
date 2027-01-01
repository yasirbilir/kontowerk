package de.kontower.kontower.identity.infrastructure.config;

import de.kontower.kontower.customer.application.CreateCustomerService;
import de.kontower.kontower.identity.application.CustomerRegistration;
import de.kontower.kontower.identity.application.PasswordHasher;
import de.kontower.kontower.identity.application.RegisterCustomerUserService;
import de.kontower.kontower.identity.application.UserRepository;
import de.kontower.kontower.identity.infrastructure.customer.CustomerModuleRegistration;
import de.kontower.kontower.identity.infrastructure.persistence.InMemoryUserRepository;
import de.kontower.kontower.identity.infrastructure.security.DelegatingPasswordHasher;
import de.kontower.kontower.shared.application.TransactionRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;

/**
 * Spring wiring for the identity module. Domain and application classes stay free of Spring
 * annotations; they are instantiated here. In the {@code postgres} profile,
 * {@code persistence.IdentityPostgresConfiguration} provides the repository.
 */
@Configuration(proxyBeanMethods = false)
public class IdentityConfiguration {

    /** Declared with the concrete type, so that the transaction runner finds it as an {@code InMemoryStore}. */
    @Bean
    @Profile("!postgres")
    InMemoryUserRepository userRepository() {
        return new InMemoryUserRepository();
    }

    @Bean
    PasswordHasher passwordHasher() {
        return new DelegatingPasswordHasher();
    }

    @Bean
    CustomerRegistration customerRegistration(CreateCustomerService createCustomerService) {
        return new CustomerModuleRegistration(createCustomerService);
    }

    @Bean
    RegisterCustomerUserService registerCustomerUserService(UserRepository userRepository,
            CustomerRegistration customerRegistration, PasswordHasher passwordHasher,
            TransactionRunner transactionRunner) {
        return new RegisterCustomerUserService(
                userRepository, customerRegistration, passwordHasher, transactionRunner);
    }
}
