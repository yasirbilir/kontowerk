package de.kontower.kontower.account.infrastructure.persistence;

import de.kontower.kontower.account.application.AccountRepository;
import de.kontower.kontower.account.application.DepositRepository;
import de.kontower.kontower.account.application.LedgerDiscrepancyFinder;
import de.kontower.kontower.account.application.LedgerRepository;
import de.kontower.kontower.account.application.TransferRepository;
import de.kontower.kontower.account.infrastructure.iban.AccountNumberSequence;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.simple.JdbcClient;

/**
 * PostgreSQL persistence for the account module, active only in the {@code postgres} profile.
 * <p>
 * It lives in the persistence package so that its classes can stay package-private. It replaces
 * the in-memory {@code accountRepository}, {@code depositRepository}, {@code ledgerRepository},
 * {@code transferRepository} and {@code accountNumberSequence} beans of {@code config.AccountConfiguration}, which are excluded in
 * this profile; the bean names are the same, so the two variants can never be registered together.
 * Transactions are configured for all modules in {@code shared.config.TransactionConfiguration}.
 * Spring Data creates {@link SpringDataAccountRepository}, {@link SpringDataDepositRepository},
 * {@link SpringDataLedgerRepository} and {@link SpringDataTransferRepository} itself; the stateless mappers need no beans of their own.
 */
@Configuration(proxyBeanMethods = false)
@Profile("postgres")
class PostgresPersistenceConfiguration {

    @Bean
    AccountRepository accountRepository(SpringDataAccountRepository springDataAccountRepository) {
        return new JpaAccountRepositoryAdapter(springDataAccountRepository, new AccountJpaMapper());
    }

    @Bean
    DepositRepository depositRepository(SpringDataDepositRepository springDataDepositRepository) {
        return new JpaDepositRepositoryAdapter(springDataDepositRepository, new DepositJpaMapper());
    }

    @Bean
    LedgerRepository ledgerRepository(SpringDataLedgerRepository springDataLedgerRepository) {
        return new JpaLedgerRepositoryAdapter(springDataLedgerRepository, new LedgerJpaMapper());
    }

    /** Has no in-memory counterpart. */
    @Bean
    LedgerDiscrepancyFinder ledgerDiscrepancyFinder(JdbcClient jdbcClient) {
        return new JdbcLedgerDiscrepancyFinder(jdbcClient);
    }

    @Bean
    TransferRepository transferRepository(SpringDataTransferRepository springDataTransferRepository) {
        return new JpaTransferRepositoryAdapter(springDataTransferRepository, new TransferJpaMapper());
    }

    /** Durable account numbers: the PostgreSQL sequence survives restarts and is shared by all instances. */
    @Bean
    AccountNumberSequence accountNumberSequence(JdbcClient jdbcClient) {
        return new JdbcAccountNumberSequence(jdbcClient);
    }
}
