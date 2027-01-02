package de.kontower.kontower.account.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.matchesPattern;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import de.kontower.kontower.account.application.AccountRepository;
import de.kontower.kontower.account.application.OpenAccountService;
import de.kontower.kontower.account.domain.Account;
import de.kontower.kontower.account.domain.AccountStatus;
import de.kontower.kontower.account.domain.Money;
import de.kontower.kontower.customer.application.CreateCustomerService;
import de.kontower.kontower.identity.application.TokenIssuer;
import de.kontower.kontower.identity.application.UserRepository;
import de.kontower.kontower.support.customer.TestCustomers;
import de.kontower.kontower.support.identity.TestCallers;
import de.kontower.kontower.support.identity.TestLogins;
import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.Currency;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

/**
 * MVC tests for {@code /accounts/{accountId}/transfers} with the real Spring wiring and the
 * in-memory repositories.
 */
@SpringBootTest
@AutoConfigureMockMvc
class AccountTransferApiTest {

    /** Valid IBAN that no KontoWerk account has. */
    private static final String UNKNOWN_IBAN = "DE89370400440532013000";

    @Autowired
    private MockMvc mockMvc;

    /** Opens and changes accounts directly, also into states that no endpoint can create. */
    @Autowired
    private AccountRepository accountRepository;

    @Autowired
    private OpenAccountService openAccountService;

    @Autowired
    private CreateCustomerService createCustomerService;

    private Account source;
    private Account target;

    @BeforeEach
    void openAccounts() {
        source = openAccount("100.00", "EUR", AccountStatus.ACTIVE);
        target = openAccount("20.00", "EUR", AccountStatus.ACTIVE);
    }

    private Account openAccount(String balance, String currency, AccountStatus status) {
        Account opened = openAccountService.openAccount(TestCallers.employee(), TestCustomers.newCustomer(createCustomerService));
        Account account = new Account(opened.id(), opened.customerId(), opened.iban(),
                Money.of(new BigDecimal(balance), Currency.getInstance(currency)), status);
        accountRepository.save(account);
        return account;
    }

    private TestLogins logins;

    @Autowired
    void createLogins(UserRepository users, TokenIssuer tokenIssuer) {
        logins = new TestLogins(users, tokenIssuer);
    }

    /** As an employee, who may do everything except for transfers. */
    private ResultActions perform(MockHttpServletRequestBuilder request) throws Exception {
        return mockMvc.perform(request.with(logins.employee()));
    }

    /** Logs in the owner of the source account; for an unknown account any other customer. */
    private RequestPostProcessor ownerOf(Object accountId) {
        return logins.customer(accountId instanceof UUID id
                ? accountRepository.findById(id).map(Account::customerId).orElse(source.customerId())
                : source.customerId());
    }

    private static String json(String targetIban, String amount, String currency) {
        return "{\"targetIban\":\"" + targetIban + "\",\"amount\":" + amount + ",\"currency\":\"" + currency + "\"}";
    }

    private ResultActions transfer(Object accountId, Object key, String json) throws Exception {
        MockHttpServletRequestBuilder request = post("/accounts/{accountId}/transfers", accountId)
                .with(ownerOf(accountId))
                .contentType(MediaType.APPLICATION_JSON).content(json);
        return mockMvc.perform(key == null ? request : request.header("Idempotency-Key", key));
    }

    private ResultActions history(Object accountId, String query) throws Exception {
        return perform(get("/accounts/" + accountId + "/transfers" + query));
    }

    private void assertBalances(String sourceBalance, String targetBalance) {
        assertThat(accountRepository.findById(source.id()).orElseThrow().balance().amount())
                .isEqualByComparingTo(sourceBalance);
        assertThat(accountRepository.findById(target.id()).orElseThrow().balance().amount())
                .isEqualByComparingTo(targetBalance);
    }

    // --- POST: success ---

    @Test
    void transferReturnsCreatedWithExactlyTheDocumentedFields() throws Exception {
        String response = transfer(source.id(), UUID.randomUUID(), json(target.iban().value(), "25.50", "EUR"))
                .andExpect(status().isCreated())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.*", hasSize(6)))
                .andExpect(jsonPath("$.transferId", matchesPattern("^[0-9a-f-]{36}$")))
                .andExpect(jsonPath("$.direction").value("OUTGOING"))
                .andExpect(jsonPath("$.counterpartyIban").value(target.iban().value()))
                .andExpect(content().string(containsString("\"amount\":25.50,")))
                .andExpect(jsonPath("$.currency").value("EUR"))
                .andReturn().getResponse().getContentAsString();

        assertThat(Instant.parse(JsonPath.<String>read(response, "$.executedAt")))
                .isBetween(Instant.now().minus(Duration.ofMinutes(1)), Instant.now());
        assertBalances("74.50", "45.50");
    }

    @Test
    void ibanMayBeWrittenInGroupsAndLowerCase() throws Exception {
        String grouped = target.iban().value().toLowerCase().replaceAll("(.{4})", "$1 ").trim();

        transfer(source.id(), UUID.randomUUID(), json(grouped, "10.00", "EUR"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.counterpartyIban").value(target.iban().value()));
    }

    /** Nothing about the other account except the IBAN the sender already knows. */
    @Test
    void responsesRevealNothingElseAboutTheTargetAccount() throws Exception {
        String created = transfer(source.id(), UUID.randomUUID(), json(target.iban().value(), "1.00", "EUR"))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        String listed = history(source.id(), "").andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();

        assertThat(List.of(created, listed)).allSatisfy(body -> assertThat(body)
                .doesNotContain(target.id().toString(), target.customerId().toString(), "balance", "21.00", "status"));
    }

    // --- POST: repeated requests ---

    @Test
    void repeatedRequestReturnsTheSameResponseAndMovesNoMoney() throws Exception {
        UUID key = UUID.randomUUID();
        String json = json(target.iban().value(), "10.00", "EUR");

        String first = transfer(source.id(), key, json).andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();

        transfer(source.id(), key, json).andExpect(status().isCreated()).andExpect(content().string(first));
        assertBalances("90.00", "30.00");
    }

    @Test
    void usedKeyWithOtherContentReturns422() throws Exception {
        UUID key = UUID.randomUUID();
        transfer(source.id(), key, json(target.iban().value(), "10.00", "EUR")).andExpect(status().isCreated());

        expectProblem(transfer(source.id(), key, json(target.iban().value(), "11.00", "EUR")), 422,
                "the idempotency key was already used for a different transfer");
        assertBalances("90.00", "30.00");
    }

    // --- POST: rejected by a rule ---

    @Test
    void insufficientFundsReturn422WithoutTheBalance() throws Exception {
        expectProblem(transfer(source.id(), UUID.randomUUID(), json(target.iban().value(), "100.01", "EUR")), 422,
                "insufficient funds");
        assertBalances("100.00", "20.00");
    }

    @Test
    void transferToTheOwnIbanReturns422() throws Exception {
        expectProblem(transfer(source.id(), UUID.randomUUID(), json(source.iban().value(), "1.00", "EUR")), 422,
                "source and target account must be different");
    }

    @Test
    void frozenSourceReturns422() throws Exception {
        Account frozen = openAccount("50.00", "EUR", AccountStatus.FROZEN);

        expectProblem(transfer(frozen.id(), UUID.randomUUID(), json(target.iban().value(), "1.00", "EUR")), 422,
                "cannot transfer: account is FROZEN");
    }

    @Test
    void otherCurrencyThanTheSourceReturns422() throws Exception {
        expectProblem(transfer(source.id(), UUID.randomUUID(), json(target.iban().value(), "1.00", "USD")), 422,
                "currency mismatch: account is in EUR but amount is in USD");
    }

    @Test
    void everyProblemWithTheTargetGivesTheSameAnswer() throws Exception {
        List<String> unusable = List.of(UNKNOWN_IBAN,
                openAccount("0.00", "EUR", AccountStatus.FROZEN).iban().value(),
                openAccount("0.00", "EUR", AccountStatus.CLOSED).iban().value(),
                openAccount("0.00", "USD", AccountStatus.ACTIVE).iban().value());

        for (String iban : unusable) {
            expectProblem(transfer(source.id(), UUID.randomUUID(), json(iban, "1.00", "EUR")), 422,
                    "the target account cannot receive this transfer");
        }
        assertBalances("100.00", "20.00");
    }

    @Test
    void unknownSourceAccountReturns404() throws Exception {
        UUID unknown = UUID.randomUUID();

        expectProblem(transfer(unknown, UUID.randomUUID(), json(target.iban().value(), "1.00", "EUR")), 404,
                "Account " + unknown + " was not found");
    }

    // --- POST: invalid requests ---

    @ParameterizedTest
    @ValueSource(strings = {
            "{}",
            "{\"amount\":1.00,\"currency\":\"EUR\"}",
            "{\"targetIban\":null,\"amount\":1.00,\"currency\":\"EUR\"}",
            "{\"targetIban\":\"\",\"amount\":1.00,\"currency\":\"EUR\"}",
            "{\"targetIban\":\"DE00370400440532013000\",\"amount\":1.00,\"currency\":\"EUR\"}",
            "{\"targetIban\":\"FR7630006000011234567890189\",\"amount\":1.00,\"currency\":\"EUR\"}",
            "{\"targetIban\":\"DE89370400440532013000\",\"currency\":\"EUR\"}",
            "{\"targetIban\":\"DE89370400440532013000\",\"amount\":0,\"currency\":\"EUR\"}",
            "{\"targetIban\":\"DE89370400440532013000\",\"amount\":-1.00,\"currency\":\"EUR\"}",
            "{\"targetIban\":\"DE89370400440532013000\",\"amount\":1.001,\"currency\":\"EUR\"}",
            "{\"targetIban\":\"DE89370400440532013000\",\"amount\":1000000000000,\"currency\":\"EUR\"}",
            "{\"targetIban\":\"DE89370400440532013000\",\"amount\":1.00}",
            "{\"targetIban\":\"DE89370400440532013000\",\"amount\":1.00,\"currency\":\"EURO\"}",
            "{\"targetIban\":"
    })
    void invalidBodyReturns400(String json) throws Exception {
        expectProblem(transfer(source.id(), UUID.randomUUID(), json), 400, null);
        assertBalances("100.00", "20.00");
    }

    @Test
    void invalidIbanIsNamedInTheAnswer() throws Exception {
        expectProblem(transfer(source.id(), UUID.randomUUID(), json("DE00370400440532013000", "1.00", "EUR")), 400,
                "targetIban is not a valid German IBAN");
    }

    @Test
    void missingOrInvalidIdempotencyKeyReturns400() throws Exception {
        String json = json(target.iban().value(), "1.00", "EUR");

        expectProblem(transfer(source.id(), null, json), 400, null)
                .andExpect(jsonPath("$.detail", containsString("Idempotency-Key")));
        expectProblem(transfer(source.id(), "not-a-uuid", json), 400, null);
        assertBalances("100.00", "20.00");
    }

    @Test
    void invalidAccountIdReturns400() throws Exception {
        expectProblem(transfer("not-a-uuid", UUID.randomUUID(), json(target.iban().value(), "1.00", "EUR")), 400, null);
        expectProblem(history("not-a-uuid", ""), 400, null);
    }

    // --- GET ---

    @Test
    void historyShowsTheTransferFromBothSides() throws Exception {
        String created = transfer(source.id(), UUID.randomUUID(), json(target.iban().value(), "25.50", "EUR"))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();

        history(source.id(), "").andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(content().string("[" + created + "]"));
        history(target.id(), "").andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].*", hasSize(6)))
                .andExpect(jsonPath("$[0].transferId").value(JsonPath.<String>read(created, "$.transferId")))
                .andExpect(jsonPath("$[0].direction").value("INCOMING"))
                .andExpect(jsonPath("$[0].counterpartyIban").value(source.iban().value()))
                .andExpect(jsonPath("$[0].amount").value(25.50));
    }

    @Test
    void historyIsNewestFirstAndPaged() throws Exception {
        for (String amount : List.of("1.00", "2.00", "3.00")) {
            transfer(source.id(), UUID.randomUUID(), json(target.iban().value(), amount, "EUR"))
                    .andExpect(status().isCreated());
            Thread.sleep(2); // a different time for every transfer
        }

        history(source.id(), "").andExpect(jsonPath("$[*].amount", contains(3.0, 2.0, 1.0)));
        history(source.id(), "?page=0&size=2").andExpect(jsonPath("$[*].amount", contains(3.0, 2.0)));
        history(source.id(), "?page=1&size=2").andExpect(jsonPath("$[*].amount", contains(1.0)));
        history(source.id(), "?page=2&size=2").andExpect(status().isOk()).andExpect(jsonPath("$", hasSize(0)));
    }

    @Test
    void historyWithoutTransfersIsAnEmptyList() throws Exception {
        history(source.id(), "").andExpect(status().isOk()).andExpect(content().string("[]"));
    }

    @Test
    void historyOfAnUnknownAccountReturns404() throws Exception {
        UUID unknown = UUID.randomUUID();

        expectProblem(history(unknown, ""), 404, "Account " + unknown + " was not found");
    }

    @ParameterizedTest
    @CsvSource({"-1,20", "1000001,20", "0,0", "0,101", "x,20", "0,x"})
    void invalidPageOrSizeReturns400(String page, String size) throws Exception {
        expectProblem(history(source.id(), "?page=" + page + "&size=" + size), 400, null);
    }

    @Test
    void largestAllowedPageAndSizeAreAccepted() throws Exception {
        history(source.id(), "?page=1000000&size=100").andExpect(status().isOk());
    }

    private static ResultActions expectProblem(ResultActions response, int status, String detail) throws Exception {
        response.andExpect(status().is(status))
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(status))
                .andExpect(jsonPath("$.trace").doesNotExist())
                .andExpect(content().string(not(containsString("Exception"))));
        return detail == null ? response : response.andExpect(jsonPath("$.detail").value(detail));
    }
}
