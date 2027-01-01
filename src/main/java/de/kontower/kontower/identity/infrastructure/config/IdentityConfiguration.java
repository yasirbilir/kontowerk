package de.kontower.kontower.identity.infrastructure.config;

import de.kontower.kontower.customer.application.CreateCustomerService;
import de.kontower.kontower.customer.application.GetCustomerService;
import de.kontower.kontower.identity.application.CreateFirstEmployeeService;
import de.kontower.kontower.identity.application.CustomerRegistration;
import de.kontower.kontower.identity.application.CustomerStatusCheck;
import de.kontower.kontower.identity.application.FindActiveUserService;
import de.kontower.kontower.identity.application.LoginAttempts;
import de.kontower.kontower.identity.application.LoginService;
import de.kontower.kontower.identity.application.PasswordHasher;
import de.kontower.kontower.identity.application.RegisterCustomerUserService;
import de.kontower.kontower.identity.application.TokenIssuer;
import de.kontower.kontower.identity.application.UserRepository;
import de.kontower.kontower.identity.infrastructure.customer.CustomerModuleRegistration;
import de.kontower.kontower.identity.infrastructure.customer.CustomerModuleStatusCheck;
import de.kontower.kontower.identity.infrastructure.persistence.InMemoryUserRepository;
import de.kontower.kontower.identity.infrastructure.security.DelegatingPasswordHasher;
import de.kontower.kontower.identity.infrastructure.security.InMemoryLoginAttempts;
import de.kontower.kontower.shared.application.TransactionRunner;
import java.time.Clock;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.core.env.Environment;

/**
 * Spring wiring for the identity module. Domain and application classes stay free of Spring
 * annotations; they are instantiated here. In the {@code postgres} profile,
 * {@code persistence.IdentityPostgresConfiguration} provides the repository. HTTP security and the access
 * tokens are configured in {@code security.SecurityConfiguration}.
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

    @Bean
    CreateFirstEmployeeService createFirstEmployeeService(UserRepository userRepository,
            PasswordHasher passwordHasher, TransactionRunner transactionRunner) {
        return new CreateFirstEmployeeService(userRepository, passwordHasher, transactionRunner);
    }

    /** Not with {@code @Value}, which would evaluate a password that contains <code>#{...}</code>. */
    @Bean
    FirstEmployeeInitializer firstEmployeeInitializer(
            CreateFirstEmployeeService createFirstEmployeeService, Environment environment) {
        return new FirstEmployeeInitializer(createFirstEmployeeService,
                environment.getProperty("kontower.first-employee.email", ""),
                environment.getProperty("kontower.first-employee.password", ""));
    }

    @Bean
    CustomerStatusCheck customerStatusCheck(GetCustomerService getCustomerService) {
        return new CustomerModuleStatusCheck(getCustomerService);
    }

    @Bean
    FindActiveUserService findActiveUserService(UserRepository userRepository,
            CustomerStatusCheck customerStatusCheck, TransactionRunner transactionRunner) {
        return new FindActiveUserService(userRepository, customerStatusCheck, transactionRunner);
    }

    /** The same in every profile, see {@link InMemoryLoginAttempts}. */
    @Bean
    LoginAttempts loginAttempts() {
        return new InMemoryLoginAttempts(Clock.systemUTC());
    }

    @Bean
    LoginService loginService(UserRepository userRepository, FindActiveUserService findActiveUserService,
            PasswordHasher passwordHasher, TokenIssuer tokenIssuer, LoginAttempts loginAttempts,
            TransactionRunner transactionRunner) {
        return new LoginService(userRepository, findActiveUserService, passwordHasher, tokenIssuer, loginAttempts,
                transactionRunner);
    }
}
