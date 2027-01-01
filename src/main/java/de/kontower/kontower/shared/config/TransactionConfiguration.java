package de.kontower.kontower.shared.config;

import de.kontower.kontower.shared.application.TransactionRunner;
import de.kontower.kontower.shared.persistence.DirectTransactionRunner;
import de.kontower.kontower.shared.persistence.InMemoryStore;
import de.kontower.kontower.shared.persistence.SpringTransactionRunner;
import java.util.List;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.transaction.PlatformTransactionManager;

/**
 * The one {@link TransactionRunner} that all modules share. A runner per module would mean separate
 * locks and separate rollbacks, so a use case across modules would not be atomic.
 * <p>
 * Both variants use the bean name {@code transactionRunner} and exclude each other by profile.
 */
@Configuration(proxyBeanMethods = false)
class TransactionConfiguration {

    /**
     * In-memory profile: rolls back every {@link InMemoryStore} bean. A module takes part by declaring
     * its in-memory repository bean with the concrete type; declared only as its port, it may not be
     * found here and would silently not be rolled back.
     */
    @Bean("transactionRunner")
    @Profile("!postgres")
    TransactionRunner directTransactionRunner(List<InMemoryStore> stores) {
        return new DirectTransactionRunner(stores.toArray(InMemoryStore[]::new));
    }

    /** Use-case transactions on the JPA transaction manager auto-configured by Spring Boot. */
    @Bean("transactionRunner")
    @Profile("postgres")
    TransactionRunner springTransactionRunner(PlatformTransactionManager transactionManager) {
        return new SpringTransactionRunner(transactionManager);
    }
}
