package de.kontower.kontower.account;

import static org.assertj.core.api.Assertions.assertThat;

import de.kontower.kontower.account.application.OpenAccountService;
import de.kontower.kontower.account.domain.Account;
import de.kontower.kontower.account.domain.AccountStatus;
import de.kontower.kontower.account.domain.Iban;
import de.kontower.kontower.account.domain.Money;
import de.kontower.kontower.account.infrastructure.customer.CustomerModuleDirectory;
import de.kontower.kontower.account.infrastructure.iban.BankNumberingPolicy;
import de.kontower.kontower.account.infrastructure.iban.InMemoryAccountNumberSequence;
import de.kontower.kontower.account.infrastructure.iban.KontoWerkIbanGenerator;
import de.kontower.kontower.account.infrastructure.persistence.InMemoryAccountRepository;
import de.kontower.kontower.customer.application.CreateCustomerService;
import de.kontower.kontower.customer.application.GetCustomerService;
import de.kontower.kontower.customer.infrastructure.persistence.InMemoryCustomerNumberGenerator;
import de.kontower.kontower.customer.infrastructure.persistence.InMemoryCustomerRepository;
import de.kontower.kontower.shared.persistence.DirectTransactionRunner;
import de.kontower.kontower.support.customer.TestCustomers;
import de.kontower.kontower.support.identity.TestCallers;
import java.math.BigDecimal;
import java.time.Clock;
import java.util.ArrayList;
import java.util.Currency;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.Test;

/** OpenAccountService wired with the real KontoWerk generator, customers and in-memory repositories. */
class OpenAccountWithKontoWerkIbanGeneratorTest {

    private final InMemoryAccountRepository repository = new InMemoryAccountRepository();
    private final InMemoryCustomerRepository customers = new InMemoryCustomerRepository();
    private final DirectTransactionRunner transactions = new DirectTransactionRunner(repository, customers);
    private final CreateCustomerService createCustomerService = new CreateCustomerService(
            customers, new InMemoryCustomerNumberGenerator(), transactions, Clock.systemUTC());
    private final OpenAccountService service = new OpenAccountService(
            repository,
            new CustomerModuleDirectory(new GetCustomerService(customers, transactions)),
            new KontoWerkIbanGenerator(
                    new InMemoryAccountNumberSequence(),
                    new BankNumberingPolicy("10020030", "001")),
            transactions);

    private UUID newCustomer() {
        return TestCustomers.newCustomer(createCustomerService);
    }

    private static String accountNumberOf(Account account) {
        return account.iban().value().substring(12);
    }

    @Test
    void firstOpenedAccountGetsFirstKontoWerkIban() {
        Account account = service.openAccount(TestCallers.employee(), newCustomer());

        assertThat(account.iban()).isEqualTo(Iban.of("DE66100200300010000001"));
        assertThat(repository.existsByIban(account.iban())).isTrue();
    }

    @Test
    void openedAccountKeepsExistingDomainDefaults() {
        Account account = service.openAccount(TestCallers.employee(), newCustomer());

        assertThat(account.status()).isEqualTo(AccountStatus.ACTIVE);
        assertThat(account.balance()).isEqualTo(Money.of(BigDecimal.ZERO, Currency.getInstance("EUR")));
    }

    @Test
    void twoAccountsOfSameCustomerGetDifferentIbans() {
        UUID customerId = newCustomer();

        Account first = service.openAccount(TestCallers.employee(), customerId);
        Account second = service.openAccount(TestCallers.employee(), customerId);

        assertThat(first.customerId()).isEqualTo(second.customerId());
        assertThat(first.iban()).isNotEqualTo(second.iban());
        assertThat(accountNumberOf(first)).isEqualTo("0010000001");
        assertThat(accountNumberOf(second)).isEqualTo("0010000002");
    }

    @Test
    void differentCustomersGetDifferentAccountNumbers() {
        Account first = service.openAccount(TestCallers.employee(), newCustomer());
        Account second = service.openAccount(TestCallers.employee(), newCustomer());

        assertThat(accountNumberOf(first)).isNotEqualTo(accountNumberOf(second));
    }

    @Test
    void concurrentAccountOpeningAssignsUniqueIbans() throws Exception {
        int threads = 8;
        int accountsPerThread = 250;
        Set<Iban> ibans = ConcurrentHashMap.newKeySet();
        CountDownLatch start = new CountDownLatch(1);

        ExecutorService executor = Executors.newFixedThreadPool(threads);
        try {
            List<Future<?>> futures = new ArrayList<>();
            for (int t = 0; t < threads; t++) {
                futures.add(executor.submit(() -> {
                    start.await();
                    for (int i = 0; i < accountsPerThread; i++) {
                        ibans.add(service.openAccount(TestCallers.employee(), newCustomer()).iban());
                    }
                    return null;
                }));
            }
            start.countDown();
            for (Future<?> future : futures) {
                future.get(); // rethrows any failure, e.g. a duplicate-IBAN rejection
            }
        } finally {
            executor.shutdownNow();
        }

        assertThat(ibans).hasSize(threads * accountsPerThread);
        ibans.forEach(iban -> assertThat(repository.existsByIban(iban)).isTrue());
    }
}
