package de.kontower.kontower.customer.infrastructure.config;

import de.kontower.kontower.customer.application.CreateCustomerService;
import de.kontower.kontower.customer.application.CustomerNumberGenerator;
import de.kontower.kontower.customer.application.CustomerRepository;
import de.kontower.kontower.customer.application.GetCustomerService;
import de.kontower.kontower.customer.infrastructure.persistence.InMemoryCustomerNumberGenerator;
import de.kontower.kontower.customer.infrastructure.persistence.InMemoryCustomerRepository;
import de.kontower.kontower.shared.application.TransactionRunner;
import java.time.Clock;
import java.time.ZoneId;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;

/**
 * Spring wiring for the customer module. Domain and application classes stay free of Spring
 * annotations; they are instantiated here. In the {@code postgres} profile,
 * {@code persistence.CustomerPostgresConfiguration} provides the repository and the number generator.
 */
@Configuration(proxyBeanMethods = false)
public class CustomerConfiguration {

    /** "Today" is the date at the bank, independent of the server's time zone. */
    private static final ZoneId BANK_TIME_ZONE = ZoneId.of("Europe/Berlin");

    /** Declared with the concrete type, so that the transaction runner finds it as an {@code InMemoryStore}. */
    @Bean
    @Profile("!postgres")
    InMemoryCustomerRepository customerRepository() {
        return new InMemoryCustomerRepository();
    }

    @Bean
    @Profile("!postgres")
    CustomerNumberGenerator customerNumberGenerator() {
        return new InMemoryCustomerNumberGenerator();
    }

    @Bean
    CreateCustomerService createCustomerService(CustomerRepository customerRepository,
            CustomerNumberGenerator customerNumberGenerator, TransactionRunner transactionRunner) {
        return new CreateCustomerService(customerRepository, customerNumberGenerator, transactionRunner,
                Clock.system(BANK_TIME_ZONE));
    }

    @Bean
    GetCustomerService getCustomerService(CustomerRepository customerRepository,
            TransactionRunner transactionRunner) {
        return new GetCustomerService(customerRepository, transactionRunner);
    }
}
