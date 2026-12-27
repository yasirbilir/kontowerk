package de.kontower.kontower.account;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import de.kontower.kontower.account.application.AccountRepository;
import de.kontower.kontower.account.application.GetAccountService;
import de.kontower.kontower.account.application.OpenAccountService;
import de.kontower.kontower.account.application.TransferRepository;
import de.kontower.kontower.account.infrastructure.persistence.InMemoryAccountRepository;
import de.kontower.kontower.account.infrastructure.persistence.InMemoryStore;
import de.kontower.kontower.account.infrastructure.persistence.JpaAccountRepositoryAdapter;
import de.kontower.kontower.account.infrastructure.persistence.JpaTransferRepositoryAdapter;
import de.kontower.kontower.support.postgres.PostgresIntegrationTest;
import java.math.BigDecimal;
import java.util.Arrays;
import java.util.Map;
import java.util.UUID;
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

        assertThat(applied).extracting(info -> info.getVersion().getVersion()).containsExactly("1", "2", "3");
        assertThat(Arrays.stream(applied).map(MigrationInfo::getState)).containsOnly(MigrationState.SUCCESS);
    }

    @Test
    void accountOpenedViaPostIsStoredInPostgresAndReadableViaGet() throws Exception {
        UUID customerId = UUID.randomUUID();

        String created = mockMvc.perform(post("/accounts")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"customerId\":\"" + customerId + "\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.customerId").value(customerId.toString()))
                .andExpect(jsonPath("$.status").value("ACTIVE"))
                .andReturn().getResponse().getContentAsString();
        String accountId = JsonPath.read(created, "$.accountId");
        String iban = JsonPath.read(created, "$.iban");

        mockMvc.perform(get("/accounts/{id}", accountId))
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
        mockMvc.perform(get("/accounts/{id}", accountId))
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

    private String openAccount() throws Exception {
        String created = mockMvc.perform(post("/accounts")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"customerId\":\"" + UUID.randomUUID() + "\"}"))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return JsonPath.read(created, "$.accountId");
    }

    private ResultActions postDeposit(String accountId, String amount, String currency) throws Exception {
        return mockMvc.perform(post("/accounts/{id}/deposits", accountId)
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
        mockMvc.perform(get("/accounts/{id}", UUID.randomUUID()))
                .andExpect(status().isNotFound());
    }
}
