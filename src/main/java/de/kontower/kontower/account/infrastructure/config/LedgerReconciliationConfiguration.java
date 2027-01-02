package de.kontower.kontower.account.infrastructure.config;

import de.kontower.kontower.account.application.ReconcileLedgerService;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * Switches on the {@link LedgerReconciliationJob}, only in the {@code postgres} profile, like
 * {@link ReconcileLedgerService} itself. {@code kontower.ledger-reconciliation.enabled=false} switches it off.
 */
@Configuration(proxyBeanMethods = false)
@Profile("postgres")
@ConditionalOnProperty(name = "kontower.ledger-reconciliation.enabled", matchIfMissing = true)
@EnableScheduling
class LedgerReconciliationConfiguration {

    @Bean
    LedgerReconciliationJob ledgerReconciliationJob(ReconcileLedgerService reconcileLedgerService) {
        return new LedgerReconciliationJob(reconcileLedgerService);
    }
}
