package de.kontower.kontower.customer.infrastructure.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.kontower.kontower.account.application.AccountRepository;
import de.kontower.kontower.account.application.OpenAccountService;
import de.kontower.kontower.account.domain.Account;
import de.kontower.kontower.customer.application.CreateCustomerService;
import de.kontower.kontower.customer.application.CustomerNumberGenerator;
import de.kontower.kontower.customer.application.CustomerRepository;
import de.kontower.kontower.customer.domain.Customer;
import de.kontower.kontower.customer.infrastructure.persistence.InMemoryCustomerNumberGenerator;
import de.kontower.kontower.customer.infrastructure.persistence.InMemoryCustomerRepository;
import de.kontower.kontower.shared.application.TransactionRunner;
import de.kontower.kontower.shared.persistence.InMemoryStore;
import de.kontower.kontower.support.identity.TestCallers;
import java.time.LocalDate;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;

/** Wiring of the customer module in the default profile, and its part in the shared rollback. */
@SpringBootTest
class CustomerConfigurationTest {

    private static final LocalDate BORN = LocalDate.of(1990, 5, 17);

    @Autowired
    private ApplicationContext context;

    @Autowired
    private TransactionRunner transactionRunner;

    @Autowired
    private CreateCustomerService createCustomerService;

    @Autowired
    private CustomerRepository customerRepository;

    @Autowired
    private OpenAccountService openAccountService;

    @Autowired
    private AccountRepository accountRepository;

    @Test
    void defaultProfileUsesTheInMemoryAdapters() {
        assertThat(context.getBeansOfType(CustomerRepository.class).values())
                .singleElement().isInstanceOf(InMemoryCustomerRepository.class);
        assertThat(context.getBeansOfType(CustomerNumberGenerator.class).values())
                .singleElement().isInstanceOf(InMemoryCustomerNumberGenerator.class);
        assertThat(context.getBeansOfType(InMemoryStore.class)).containsKey("customerRepository");
        assertThat(context.getBeansOfType(TransactionRunner.class)).hasSize(1);
    }

    /** Uses the runner of the application, so this fails if the repository is not one of its stores. */
    @Test
    void createdCustomerIsRolledBackWhenALaterStepFails() {
        AtomicReference<Customer> created = new AtomicReference<>();

        assertThatThrownBy(() -> transactionRunner.inTransaction(() -> {
            created.set(createCustomerService.createCustomer("Ada", "Lovelace", BORN));
            assertThat(customerRepository.findById(created.get().id())).isPresent();
            throw new IllegalStateException("later step failed");
        })).hasMessage("later step failed");

        assertThat(customerRepository.findById(created.get().id())).isEmpty();
    }

    @Test
    void changesOfTwoModulesAreRolledBackTogether() {
        AtomicReference<Customer> customer = new AtomicReference<>();
        AtomicReference<Account> account = new AtomicReference<>();

        assertThatThrownBy(() -> transactionRunner.inTransaction(() -> {
            customer.set(createCustomerService.createCustomer("Ada", "Lovelace", BORN));
            account.set(openAccountService.openAccount(TestCallers.employee(), customer.get().id()));
            throw new IllegalStateException("later step failed");
        })).hasMessage("later step failed");

        assertThat(customerRepository.findById(customer.get().id())).isEmpty();
        assertThat(accountRepository.findById(account.get().id())).isEmpty();
    }
}
