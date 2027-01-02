package de.kontower.kontower.account.infrastructure.config;

import de.kontower.kontower.account.application.AccountRepository;
import de.kontower.kontower.account.application.CustomerDirectory;
import de.kontower.kontower.account.application.DepositRepository;
import de.kontower.kontower.account.application.DepositService;
import de.kontower.kontower.account.application.GetAccountService;
import de.kontower.kontower.account.application.GetTransferHistoryService;
import de.kontower.kontower.account.application.IbanGenerator;
import de.kontower.kontower.account.application.LedgerDiscrepancyFinder;
import de.kontower.kontower.account.application.LedgerRepository;
import de.kontower.kontower.account.application.OpenAccountService;
import de.kontower.kontower.account.application.ReconcileLedgerService;
import de.kontower.kontower.account.application.TransferRepository;
import de.kontower.kontower.account.application.TransferService;
import de.kontower.kontower.account.infrastructure.customer.CustomerModuleDirectory;
import de.kontower.kontower.account.infrastructure.iban.AccountNumberSequence;
import de.kontower.kontower.account.infrastructure.iban.BankNumberingPolicy;
import de.kontower.kontower.account.infrastructure.iban.InMemoryAccountNumberSequence;
import de.kontower.kontower.account.infrastructure.iban.KontoWerkIbanGenerator;
import de.kontower.kontower.account.infrastructure.persistence.InMemoryAccountRepository;
import de.kontower.kontower.account.infrastructure.persistence.InMemoryDepositRepository;
import de.kontower.kontower.account.infrastructure.persistence.InMemoryLedgerRepository;
import de.kontower.kontower.account.infrastructure.persistence.InMemoryTransferRepository;
import de.kontower.kontower.customer.application.GetCustomerService;
import de.kontower.kontower.shared.application.TransactionRunner;
import java.time.Clock;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;

/**
 * Spring wiring for the account module. Domain and application classes stay free of
 * Spring annotations; they are instantiated here.
 * <p>
 * The repositories and the {@link AccountNumberSequence} depend on the profile: the in-memory
 * implementations below are used unless the {@code postgres} profile is active, in which case
 * {@code persistence.PostgresPersistenceConfiguration} provides the JPA adapters and the PostgreSQL
 * sequence instead. The beans have the same names in both places, so
 * the two variants can never exist together. The {@link TransactionRunner} is shared by all modules
 * and comes from {@code shared.config.TransactionConfiguration}.
 * <p>
 * The in-memory repository beans are declared with their concrete types, so that Spring finds them as
 * {@code InMemoryStore} and the transaction runner can roll them back.
 */
@Configuration(proxyBeanMethods = false)
public class AccountConfiguration {

    /** Fictional KontoWerk bank code (BLZ) used for simulation only; not a real assigned bank code. */
    static final String KONTOWERK_BANK_CODE = "10020030";
    static final String DEFAULT_BRANCH_CODE = "001";

    @Bean
    @Profile("!postgres")
    InMemoryAccountRepository accountRepository() {
        return new InMemoryAccountRepository();
    }

    @Bean
    @Profile("!postgres")
    InMemoryDepositRepository depositRepository() {
        return new InMemoryDepositRepository();
    }

    @Bean
    @Profile("!postgres")
    InMemoryLedgerRepository ledgerRepository() {
        return new InMemoryLedgerRepository();
    }

    @Bean
    @Profile("!postgres")
    InMemoryTransferRepository transferRepository() {
        return new InMemoryTransferRepository();
    }

    @Bean
    @Profile("!postgres")
    AccountNumberSequence accountNumberSequence() {
        return new InMemoryAccountNumberSequence();
    }

    @Bean
    IbanGenerator ibanGenerator(AccountNumberSequence accountNumberSequence) {
        return new KontoWerkIbanGenerator(
                accountNumberSequence, new BankNumberingPolicy(KONTOWERK_BANK_CODE, DEFAULT_BRANCH_CODE));
    }

    /** The same in every profile: the customer module chooses its own repository. */
    @Bean
    CustomerDirectory customerDirectory(GetCustomerService getCustomerService) {
        return new CustomerModuleDirectory(getCustomerService);
    }

    @Bean
    OpenAccountService openAccountService(AccountRepository accountRepository, CustomerDirectory customerDirectory,
            IbanGenerator ibanGenerator, TransactionRunner transactionRunner) {
        return new OpenAccountService(accountRepository, customerDirectory, ibanGenerator, transactionRunner);
    }

    @Bean
    GetAccountService getAccountService(AccountRepository accountRepository, TransactionRunner transactionRunner) {
        return new GetAccountService(accountRepository, transactionRunner);
    }

    @Bean
    DepositService depositService(AccountRepository accountRepository, DepositRepository depositRepository,
            LedgerRepository ledgerRepository, TransactionRunner transactionRunner) {
        return new DepositService(
                accountRepository, depositRepository, ledgerRepository, transactionRunner, Clock.systemUTC());
    }

    @Bean
    TransferService transferService(AccountRepository accountRepository, TransferRepository transferRepository,
            LedgerRepository ledgerRepository, TransactionRunner transactionRunner) {
        return new TransferService(
                accountRepository, transferRepository, ledgerRepository, transactionRunner, Clock.systemUTC());
    }

    @Bean
    GetTransferHistoryService getTransferHistoryService(AccountRepository accountRepository,
            TransferRepository transferRepository, TransactionRunner transactionRunner) {
        return new GetTransferHistoryService(accountRepository, transferRepository, transactionRunner);
    }

    /** Only with a database: in memory, nothing can change a balance without the ledger. */
    @Bean
    @Profile("postgres")
    ReconcileLedgerService reconcileLedgerService(LedgerDiscrepancyFinder ledgerDiscrepancyFinder,
            TransactionRunner transactionRunner) {
        return new ReconcileLedgerService(ledgerDiscrepancyFinder, transactionRunner);
    }
}
