package de.kontower.kontower.account.infrastructure.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.kontower.kontower.account.application.AccountRepository;
import de.kontower.kontower.account.application.CustomerDirectory;
import de.kontower.kontower.account.application.DepositRepository;
import de.kontower.kontower.account.application.DepositService;
import de.kontower.kontower.account.application.GetAccountService;
import de.kontower.kontower.account.application.GetTransferHistoryService;
import de.kontower.kontower.account.application.IbanGenerator;
import de.kontower.kontower.account.application.LedgerRepository;
import de.kontower.kontower.account.application.OpenAccountService;
import de.kontower.kontower.account.application.ReconcileLedgerService;
import de.kontower.kontower.account.application.TransferRepository;
import de.kontower.kontower.account.application.TransferService;
import de.kontower.kontower.account.domain.Account;
import de.kontower.kontower.account.domain.Deposit;
import de.kontower.kontower.account.domain.LedgerTransaction;
import de.kontower.kontower.account.domain.Money;
import de.kontower.kontower.account.domain.Transfer;
import de.kontower.kontower.account.infrastructure.iban.AccountNumberSequence;
import de.kontower.kontower.account.infrastructure.iban.InMemoryAccountNumberSequence;
import de.kontower.kontower.account.infrastructure.iban.KontoWerkIbanGenerator;
import de.kontower.kontower.account.infrastructure.persistence.InMemoryAccountRepository;
import de.kontower.kontower.account.infrastructure.persistence.InMemoryDepositRepository;
import de.kontower.kontower.account.infrastructure.persistence.InMemoryLedgerRepository;
import de.kontower.kontower.account.infrastructure.persistence.InMemoryTransferRepository;
import de.kontower.kontower.account.infrastructure.persistence.JpaAccountRepositoryAdapter;
import de.kontower.kontower.customer.application.CreateCustomerService;
import de.kontower.kontower.shared.application.TransactionRunner;
import de.kontower.kontower.shared.persistence.DirectTransactionRunner;
import de.kontower.kontower.support.customer.TestCustomers;
import de.kontower.kontower.support.identity.TestCallers;
import jakarta.persistence.EntityManagerFactory;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.Currency;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import javax.sql.DataSource;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;
import org.springframework.data.repository.Repository;

@SpringBootTest
class AccountConfigurationTest {

    @Autowired
    private ApplicationContext context;

    @Autowired
    private OpenAccountService openAccountService;

    @Autowired
    private AccountRepository accountRepository;

    @Autowired
    private CreateCustomerService createCustomerService;

    @Autowired
    private DepositRepository depositRepository;

    @Autowired
    private LedgerRepository ledgerRepository;

    @Autowired
    private TransferRepository transferRepository;

    @Autowired
    private TransactionRunner transactionRunner;

    @Test
    void wiresExactlyOneBeanPerAccountComponent() {
        assertThat(context.getBeansOfType(AccountRepository.class)).hasSize(1);
        assertThat(context.getBeansOfType(DepositRepository.class)).hasSize(1);
        assertThat(context.getBeansOfType(LedgerRepository.class)).hasSize(1);
        assertThat(context.getBeansOfType(TransferRepository.class)).hasSize(1);
        assertThat(context.getBeansOfType(AccountNumberSequence.class)).hasSize(1);
        assertThat(context.getBeansOfType(TransactionRunner.class)).hasSize(1);
        assertThat(context.getBeansOfType(IbanGenerator.class)).hasSize(1);
        assertThat(context.getBeansOfType(CustomerDirectory.class)).hasSize(1);
        assertThat(context.getBeansOfType(OpenAccountService.class)).hasSize(1);
        assertThat(context.getBeansOfType(GetAccountService.class)).hasSize(1);
        assertThat(context.getBeansOfType(DepositService.class)).hasSize(1);
        assertThat(context.getBeansOfType(TransferService.class)).hasSize(1);
        assertThat(context.getBeansOfType(GetTransferHistoryService.class)).hasSize(1);
    }

    @Test
    void usesKontoWerkGeneratorAndInMemoryRepository() {
        assertThat(context.getBean(IbanGenerator.class)).isInstanceOf(KontoWerkIbanGenerator.class);
        assertThat(context.getBean(AccountRepository.class)).isInstanceOf(InMemoryAccountRepository.class);
        assertThat(context.getBean(DepositRepository.class)).isInstanceOf(InMemoryDepositRepository.class);
        assertThat(context.getBean(LedgerRepository.class)).isInstanceOf(InMemoryLedgerRepository.class);
        assertThat(context.getBean(TransferRepository.class)).isInstanceOf(InMemoryTransferRepository.class);
        assertThat(context.getBean(AccountNumberSequence.class)).isInstanceOf(InMemoryAccountNumberSequence.class);
        assertThat(context.getBean(TransactionRunner.class)).isInstanceOf(DirectTransactionRunner.class);
    }

    @Test
    void failedUseCaseIsRolledBackInTheInMemoryRepositories() {
        AtomicReference<Account> opened = new AtomicReference<>();
        UUID idempotencyKey = UUID.randomUUID();
        UUID ledgerTransactionId = UUID.randomUUID();

        assertThatThrownBy(() -> transactionRunner.inTransaction(() -> {
            Account source = openAccountService.openAccount(TestCallers.employee(), TestCustomers.newCustomer(createCustomerService));
            Account target = openAccountService.openAccount(TestCallers.employee(), TestCustomers.newCustomer(createCustomerService));
            transferRepository.save(new Transfer(UUID.randomUUID(), source.id(), source.iban(),
                    target.id(), target.iban(), Money.of(BigDecimal.TEN, Currency.getInstance("EUR")),
                    Instant.now(), idempotencyKey));
            Money ten = Money.of(BigDecimal.TEN, Currency.getInstance("EUR"));
            depositRepository.save(new Deposit(
                    UUID.randomUUID(), source.id(), ten, ten, Instant.now(), idempotencyKey));
            ledgerRepository.save(LedgerTransaction.openingBalance(
                    ledgerTransactionId, source.id(), ten, Instant.now()));
            opened.set(source);
            throw new IllegalStateException("later step failed");
        })).hasMessage("later step failed");

        assertThat(accountRepository.findById(opened.get().id())).isEmpty();
        assertThat(accountRepository.existsByIban(opened.get().iban())).isFalse();
        assertThat(depositRepository.findByIdempotencyKey(opened.get().id(), idempotencyKey)).isEmpty();
        assertThat(ledgerRepository.findById(ledgerTransactionId)).isEmpty();
        assertThat(transferRepository.findByIdempotencyKey(opened.get().id(), idempotencyKey)).isEmpty();
    }

    @Test
    void defaultProfileStartsNoDatabaseInfrastructure() {
        assertThat(context.getEnvironment().getActiveProfiles()).isEmpty();
        assertThat(context.getBeansOfType(JpaAccountRepositoryAdapter.class)).isEmpty();
        assertThat(context.getBeansOfType(ReconcileLedgerService.class)).isEmpty();
        assertThat(context.getBeanNamesForType(DataSource.class)).isEmpty();
        assertThat(context.getBeanNamesForType(Flyway.class)).isEmpty();
        assertThat(context.getBeanNamesForType(EntityManagerFactory.class)).isEmpty();
        assertThat(context.getBeanNamesForType(Repository.class)).isEmpty();
    }

    @Test
    void openedAccountGetsIbanWithKontoWerkBankCodeAndBranch() {
        // The Spring context (and its sequence) may be shared with other tests,
        // so only the structure is asserted here, not a specific serial number.
        Account account = openAccountService.openAccount(TestCallers.employee(), TestCustomers.newCustomer(createCustomerService));

        String iban = account.iban().value();
        assertThat(iban).hasSize(22).startsWith("DE");
        assertThat(iban.substring(4, 12)).isEqualTo(AccountConfiguration.KONTOWERK_BANK_CODE);
        assertThat(iban.substring(12, 15)).isEqualTo(AccountConfiguration.DEFAULT_BRANCH_CODE);
    }
}
