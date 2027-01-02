package de.kontower.kontower.account;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import de.kontower.kontower.account.application.AccountRepository;
import de.kontower.kontower.account.application.GetAccountService;
import de.kontower.kontower.account.application.OpenAccountService;
import de.kontower.kontower.account.application.TransferRepository;
import de.kontower.kontower.account.infrastructure.persistence.InMemoryAccountRepository;
import de.kontower.kontower.account.infrastructure.persistence.JpaAccountRepositoryAdapter;
import de.kontower.kontower.account.infrastructure.persistence.JpaTransferRepositoryAdapter;
import de.kontower.kontower.customer.application.CreateCustomerService;
import de.kontower.kontower.customer.application.CustomerRepository;
import de.kontower.kontower.identity.application.TokenIssuer;
import de.kontower.kontower.identity.application.UserRepository;
import de.kontower.kontower.shared.application.TransactionRunner;
import de.kontower.kontower.shared.persistence.InMemoryStore;
import de.kontower.kontower.support.customer.TestCustomers;
import de.kontower.kontower.support.identity.TestCallers;
import de.kontower.kontower.support.identity.TestLogins;
import de.kontower.kontower.support.postgres.PostgresIntegrationTest;
import java.math.BigDecimal;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicReference;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.MigrationInfo;
import org.flywaydb.core.api.MigrationState;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationContext;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

/**
 * The whole account module in the {@code postgres} profile: Spring wiring, Flyway and the
 * REST API, backed by PostgreSQL in Docker.
 */
@PostgresIntegrationTest
class AccountApiPostgresTest {

    @Autowired
    private ApplicationContext context;

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private Flyway flyway;

    @Autowired
    private JdbcClient jdbc;

    @Autowired
    private CreateCustomerService createCustomerService;

    @Autowired
    private CustomerRepository customerRepository;

    @Autowired
    private OpenAccountService openAccountService;

    @Autowired
    private TransactionRunner transactionRunner;

    private TestLogins logins;

    @Autowired
    void createLogins(UserRepository users, TokenIssuer tokenIssuer) {
        logins = new TestLogins(users, tokenIssuer);
    }

    /** As an employee, who may do everything except for transfers. */
    private ResultActions perform(MockHttpServletRequestBuilder request) throws Exception {
        return mockMvc.perform(request.with(logins.employee()));
    }

    private UUID newCustomer() {
        return TestCustomers.newCustomer(createCustomerService);
    }

    @Test
    void usesTheJpaAdapterAsTheOnlyAccountRepository() {
        Map<String, AccountRepository> repositories = context.getBeansOfType(AccountRepository.class);

        assertThat(repositories).containsOnlyKeys("accountRepository");
        assertThat(repositories.get("accountRepository")).isInstanceOf(JpaAccountRepositoryAdapter.class);
        assertThat(context.getBeansOfType(InMemoryAccountRepository.class)).isEmpty();
        assertThat(context.getBeansOfType(InMemoryStore.class)).isEmpty();
        assertThat(context.getBeansOfType(OpenAccountService.class)).hasSize(1);
        assertThat(context.getBeansOfType(GetAccountService.class)).hasSize(1);
    }

    @Test
    void usesTheJpaAdapterAsTheOnlyTransferRepository() {
        assertThat(context.getBeansOfType(TransferRepository.class)).hasSize(1);
        assertThat(context.getBean(TransferRepository.class)).isInstanceOf(JpaTransferRepositoryAdapter.class);
    }

    @Test
    void flywayAppliedAllMigrations() {
        MigrationInfo[] applied = flyway.info().applied();

        assertThat(applied).extracting(info -> info.getVersion().getVersion()).containsExactly(
                "1", "2", "3", "4", "5", "6", "7", "8", "9", "10");
        assertThat(Arrays.stream(applied).map(MigrationInfo::getState)).containsOnly(MigrationState.SUCCESS);
    }

    @Test
    void accountOpenedViaPostIsStoredInPostgresAndReadableViaGet() throws Exception {
        UUID customerId = newCustomer();

        String created = perform(post("/accounts")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"customerId\":\"" + customerId + "\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.customerId").value(customerId.toString()))
                .andExpect(jsonPath("$.status").value("ACTIVE"))
                .andReturn().getResponse().getContentAsString();
        String accountId = JsonPath.read(created, "$.accountId");
        String iban = JsonPath.read(created, "$.iban");

        perform(get("/accounts/{id}", accountId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.accountId").value(accountId))
                .andExpect(jsonPath("$.customerId").value(customerId.toString()))
                .andExpect(jsonPath("$.iban").value(iban))
                .andExpect(jsonPath("$.balance").value(0.00))
                .andExpect(jsonPath("$.currency").value("EUR"))
                .andExpect(jsonPath("$.status").value("ACTIVE"));

        Map<String, Object> row = jdbc.sql("""
                        SELECT customer_id, iban, balance_amount, balance_currency, status, version
                        FROM account WHERE id = ?""")
                .param(UUID.fromString(accountId))
                .query()
                .singleRow();
        assertThat(row.get("customer_id")).isEqualTo(customerId);
        assertThat(row.get("iban")).isEqualTo(iban);
        assertThat((BigDecimal) row.get("balance_amount")).isEqualByComparingTo("0.00");
        assertThat(row.get("balance_currency")).isEqualTo("EUR");
        assertThat(row.get("status")).isEqualTo("ACTIVE");
        assertThat(row.get("version")).isEqualTo(0L);
    }

    // --- only active customers can open an account ---

    @Test
    void unknownCustomerIsRejectedAndNothingIsStored() throws Exception {
        assertAccountOpeningRejected(UUID.randomUUID());
    }

    @Test
    void blockedCustomerIsRejectedAndNothingIsStored() throws Exception {
        assertAccountOpeningRejected(TestCustomers.newBlockedCustomer(createCustomerService, customerRepository));
    }

    private void assertAccountOpeningRejected(UUID customerId) throws Exception {
        long lastSerial = lastAccountSerial();

        perform(post("/accounts")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"customerId\":\"" + customerId + "\"}"))
                .andExpect(status().is(422))
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.detail").value("the customer does not exist or is not active"));

        assertThat(accountsOf(customerId)).isZero();
        assertThat(lastAccountSerial()).as("no account number is used").isEqualTo(lastSerial);
    }

    /** The customer is not committed yet when the account is opened, so both must share a transaction. */
    @Test
    void customerAndAccountAreStoredOrRolledBackTogether() {
        UUID stored = transactionRunner.inTransaction(
                () -> openAccountService.openAccount(TestCallers.employee(), newCustomer()).customerId());
        assertThat(accountsOf(stored)).isEqualTo(1);

        AtomicReference<UUID> rolledBack = new AtomicReference<>();
        assertThatThrownBy(() -> transactionRunner.inTransaction(() -> {
            rolledBack.set(openAccountService.openAccount(TestCallers.employee(), newCustomer()).customerId());
            throw new IllegalStateException("later step failed");
        })).hasMessage("later step failed");

        assertThat(accountsOf(rolledBack.get())).isZero();
        assertThat(customerRepository.findById(rolledBack.get())).isEmpty();
    }

    private int accountsOf(UUID customerId) {
        return jdbc.sql("SELECT count(*) FROM account WHERE customer_id = ?").param(customerId)
                .query(Integer.class).single();
    }

    private long lastAccountSerial() {
        return jdbc.sql("SELECT last_value FROM account_number_serial_seq").query(Long.class).single();
    }

    @Test
    void depositViaPostIsStoredInPostgresAndIncrementsTheVersion() throws Exception {
        String accountId = openAccount();
        assertThat(rowOf(accountId).get("version")).isEqualTo(0L);

        postDeposit(accountId, "25.50", "EUR")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.balance").value(25.50));

        Map<String, Object> row = rowOf(accountId);
        assertThat((BigDecimal) row.get("balance_amount")).isEqualByComparingTo("25.50");
        assertThat(row.get("balance_currency")).isEqualTo("EUR");
        assertThat(row.get("version")).isEqualTo(1L);
        perform(get("/accounts/{id}", accountId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.balance").value(25.50));
    }

    @Test
    void rejectedDepositLeavesTheStoredRowUnchanged() throws Exception {
        String accountId = openAccount();
        Map<String, Object> before = rowOf(accountId);

        postDeposit(accountId, "25.50", "USD").andExpect(status().is(422));

        assertThat(rowOf(accountId)).isEqualTo(before);
    }

    @Test
    void transferViaPostIsStoredInPostgresAndShownInBothHistories() throws Exception {
        String sourceId = openAccount();
        String targetId = openAccount();
        postDeposit(sourceId, "100.00", "EUR").andExpect(status().isOk());

        String created = postTransfer(sourceId, ibanOf(targetId), "25.50", UUID.randomUUID())
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();

        assertThat((BigDecimal) rowOf(sourceId).get("balance_amount")).isEqualByComparingTo("74.50");
        assertThat(rowOf(sourceId).get("version")).isEqualTo(2L);
        assertThat((BigDecimal) rowOf(targetId).get("balance_amount")).isEqualByComparingTo("25.50");
        assertThat(rowOf(targetId).get("version")).isEqualTo(1L);
        // identical, including the time, although it was read from the database again
        perform(get("/accounts/{id}/transfers", sourceId))
                .andExpect(status().isOk())
                .andExpect(content().string("[" + created + "]"));
        perform(get("/accounts/{id}/transfers", targetId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].direction").value("INCOMING"))
                .andExpect(jsonPath("$[0].counterpartyIban").value(ibanOf(sourceId)));
    }

    @Test
    void rejectedTransferChangesNoRow() throws Exception {
        String sourceId = openAccount();
        String targetId = openAccount();
        Map<String, Object> sourceBefore = rowOf(sourceId);
        Map<String, Object> targetBefore = rowOf(targetId);

        postTransfer(sourceId, ibanOf(targetId), "0.01", UUID.randomUUID()).andExpect(status().is(422));

        assertThat(rowOf(sourceId)).isEqualTo(sourceBefore);
        assertThat(rowOf(targetId)).isEqualTo(targetBefore);
        perform(get("/accounts/{id}/transfers", sourceId)).andExpect(content().string("[]"));
    }

    @Test
    void parallelRequestsWithTheSameKeyAllGetTheSameResponse() throws Exception {
        String sourceId = openAccount();
        String targetId = openAccount();
        String targetIban = ibanOf(targetId);
        postDeposit(sourceId, "100.00", "EUR").andExpect(status().isOk());

        try (ExecutorService clients = Executors.newFixedThreadPool(4)) {
            for (int round = 0; round < 10; round++) {
                UUID key = UUID.randomUUID();
                Callable<String> request = () -> postTransfer(sourceId, targetIban, "1.00", key)
                        .andExpect(status().isCreated())
                        .andReturn().getResponse().getContentAsString();
                Set<String> responses = new HashSet<>();
                for (Future<String> response : clients.invokeAll(Collections.nCopies(4, request))) {
                    responses.add(response.get());
                }
                assertThat(responses).hasSize(1);
            }
        }

        assertThat((BigDecimal) rowOf(sourceId).get("balance_amount")).isEqualByComparingTo("90.00");
        assertThat((BigDecimal) rowOf(targetId).get("balance_amount")).isEqualByComparingTo("10.00");
        assertThat(postedTransfersByTheOwner(sourceId)).isEqualTo(10);
    }

    @Test
    void usedKeyWithAnotherTransferAmountReturns422AndPostsNothing() throws Exception {
        String sourceId = openAccount();
        String targetIban = ibanOf(openAccount());
        UUID key = UUID.randomUUID();
        postDeposit(sourceId, "100.00", "EUR").andExpect(status().isOk());
        postTransfer(sourceId, targetIban, "10.00", key).andExpect(status().isCreated());

        postTransfer(sourceId, targetIban, "20.00", key).andExpect(status().is(422));

        assertThat((BigDecimal) rowOf(sourceId).get("balance_amount")).isEqualByComparingTo("90.00");
        assertThat(postedTransfersByTheOwner(sourceId)).isEqualTo(1);
    }

    /** Ledger transactions whose initiator is the user of the customer who owns the source account. */
    private int postedTransfersByTheOwner(String sourceId) {
        return jdbc.sql("""
                        SELECT count(*) FROM ledger_transaction l
                        JOIN transfer t ON t.id = l.transfer_id
                        JOIN account a ON a.id = t.source_account_id
                        JOIN app_user u ON u.id = l.initiated_by AND u.customer_id = a.customer_id
                        WHERE a.id = ?""")
                .param(UUID.fromString(sourceId)).query(Integer.class).single();
    }

    /** The stored row, not the current account, answers the repeated request. */
    @Test
    void repeatedDepositGetsTheFirstAnswerAfterATransfer() throws Exception {
        String accountId = openAccount();
        UUID key = UUID.randomUUID();
        String first = postDeposit(accountId, "100.00", "EUR", key).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        postTransfer(accountId, ibanOf(openAccount()), "30.00", UUID.randomUUID()).andExpect(status().isCreated());

        postDeposit(accountId, "100.00", "EUR", key).andExpect(status().isOk())
                .andExpect(content().string(first))
                .andExpect(jsonPath("$.balance").value(100.00));

        assertThat((BigDecimal) rowOf(accountId).get("balance_amount")).isEqualByComparingTo("70.00");
    }

    @Test
    void parallelDepositsWithTheSameKeyGetTheSameAnswerAndAddTheMoneyOnce() throws Exception {
        String accountId = openAccount();
        try (ExecutorService clients = Executors.newFixedThreadPool(4)) {
            for (int round = 0; round < 10; round++) {
                UUID key = UUID.randomUUID();
                Callable<String> request = () -> postDeposit(accountId, "1.00", "EUR", key)
                        .andExpect(status().isOk())
                        .andReturn().getResponse().getContentAsString();
                Set<String> responses = new HashSet<>();
                for (Future<String> response : clients.invokeAll(Collections.nCopies(4, request))) {
                    responses.add(response.get());
                }
                assertThat(responses).hasSize(1);
            }
        }

        assertThat((BigDecimal) rowOf(accountId).get("balance_amount")).isEqualByComparingTo("10.00");
        assertThat(jdbc.sql("SELECT count(*) FROM deposit WHERE account_id = ?").param(UUID.fromString(accountId))
                .query(Integer.class).single()).isEqualTo(10);
        assertThat(postedDepositsByEmployees(accountId)).isEqualTo(10);
    }

    @Test
    void usedKeyWithAnotherAmountReturns422AndPostsNothing() throws Exception {
        String accountId = openAccount();
        UUID key = UUID.randomUUID();
        postDeposit(accountId, "25.50", "EUR", key).andExpect(status().isOk());

        postDeposit(accountId, "30.00", "EUR", key).andExpect(status().is(422));

        assertThat((BigDecimal) rowOf(accountId).get("balance_amount")).isEqualByComparingTo("25.50");
        assertThat(postedDepositsByEmployees(accountId)).isEqualTo(1);
    }

    /** Ledger transactions whose initiator is a stored user with the role EMPLOYEE: the one who was logged in. */
    private int postedDepositsByEmployees(String accountId) {
        return jdbc.sql("""
                        SELECT count(*) FROM ledger_transaction t
                        JOIN deposit d ON d.id = t.deposit_id
                        JOIN app_user u ON u.id = t.initiated_by AND u.role = 'EMPLOYEE'
                        WHERE d.account_id = ?""")
                .param(UUID.fromString(accountId)).query(Integer.class).single();
    }

    private ResultActions postTransfer(String sourceId, String targetIban, String amount, UUID key) throws Exception {
        return mockMvc.perform(post("/accounts/{id}/transfers", sourceId).with(ownerOf(sourceId))
                .header("Idempotency-Key", key)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"targetIban\":\"" + targetIban + "\",\"amount\":" + amount + ",\"currency\":\"EUR\"}"));
    }

    private RequestPostProcessor ownerOf(String accountId) {
        return logins.customer(jdbc.sql("SELECT customer_id FROM account WHERE id = ?")
                .param(UUID.fromString(accountId)).query(UUID.class).single());
    }

    private String ibanOf(String accountId) {
        return jdbc.sql("SELECT iban FROM account WHERE id = ?").param(UUID.fromString(accountId))
                .query(String.class).single();
    }

    private String openAccount() throws Exception {
        String created = perform(post("/accounts")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"customerId\":\"" + newCustomer() + "\"}"))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return JsonPath.read(created, "$.accountId");
    }

    private ResultActions postDeposit(String accountId, String amount, String currency) throws Exception {
        return postDeposit(accountId, amount, currency, UUID.randomUUID());
    }

    private ResultActions postDeposit(String accountId, String amount, String currency, UUID key) throws Exception {
        return perform(post("/accounts/{id}/deposits", accountId)
                .header("Idempotency-Key", key)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"amount\":" + amount + ",\"currency\":\"" + currency + "\"}"));
    }

    private Map<String, Object> rowOf(String accountId) {
        return jdbc.sql("SELECT balance_amount, balance_currency, status, version FROM account WHERE id = ?")
                .param(UUID.fromString(accountId))
                .query()
                .singleRow();
    }

    @Test
    void unknownAccountStillReturns404() throws Exception {
        perform(get("/accounts/{id}", UUID.randomUUID()))
                .andExpect(status().isNotFound());
    }
}
