package de.kontower.kontower.account.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.matchesPattern;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import de.kontower.kontower.account.application.AccountRepository;
import de.kontower.kontower.account.domain.Account;
import de.kontower.kontower.customer.application.CreateCustomerService;
import de.kontower.kontower.customer.application.CustomerRepository;
import de.kontower.kontower.customer.domain.Customer;
import de.kontower.kontower.identity.application.TokenIssuer;
import de.kontower.kontower.identity.application.UserRepository;
import de.kontower.kontower.support.customer.TestCustomers;
import de.kontower.kontower.support.identity.TestLogins;
import java.util.UUID;
import java.util.function.Consumer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/**
 * End-to-end MVC tests for the account endpoints with the real Spring wiring
 * (OpenAccountService, KontoWerk IBAN generator, in-memory repository).
 */
@SpringBootTest
@AutoConfigureMockMvc
class AccountControllerTest {

    private static final String UUID_PATTERN = "^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$";
    /** DE + check digits + fictional KontoWerk BLZ 10020030 + branch 001 + 7-digit serial. */
    private static final String KONTOWERK_IBAN_PATTERN = "^DE\\d{2}10020030001\\d{7}$";

    @Autowired
    private MockMvc mockMvc;

    /** Only for account states that no endpoint can create yet, e.g. FROZEN. */
    @Autowired
    private AccountRepository accountRepository;

    @Autowired
    private CreateCustomerService createCustomerService;

    /** Only to block a customer, which no endpoint can do yet. */
    @Autowired
    private CustomerRepository customerRepository;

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

    private ResultActions postAccounts(String json) throws Exception {
        return perform(post("/accounts").contentType(MediaType.APPLICATION_JSON).content(json));
    }

    private static String body(UUID customerId) {
        return "{\"customerId\":\"" + customerId + "\"}";
    }

    // --- success ---

    @Test
    void validRequestReturnsCreatedAccount() throws Exception {
        UUID customerId = newCustomer();

        postAccounts(body(customerId))
                .andExpect(status().isCreated())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.accountId", matchesPattern(UUID_PATTERN)))
                .andExpect(jsonPath("$.customerId").value(customerId.toString()))
                .andExpect(jsonPath("$.iban", matchesPattern(KONTOWERK_IBAN_PATTERN)))
                .andExpect(jsonPath("$.currency").value("EUR"))
                .andExpect(jsonPath("$.status").value("ACTIVE"));
    }

    @Test
    void responseContainsExactlyTheDocumentedFields() throws Exception {
        postAccounts(body(newCustomer()))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.*", hasSize(6)))
                .andExpect(jsonPath("$.accountId").exists())
                .andExpect(jsonPath("$.customerId").exists())
                .andExpect(jsonPath("$.iban").exists())
                .andExpect(jsonPath("$.balance").exists())
                .andExpect(jsonPath("$.currency").exists())
                .andExpect(jsonPath("$.status").exists());
    }

    @Test
    void balanceIsSerializedAsZeroWithTwoDecimals() throws Exception {
        postAccounts(body(newCustomer()))
                .andExpect(status().isCreated())
                .andExpect(content().string(containsString("\"balance\":0.00")));
    }

    @Test
    void twoRequestsCreateDifferentAccountNumbersAndIbans() throws Exception {
        UUID customerId = newCustomer();

        String first = postAccounts(body(customerId)).andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        String second = postAccounts(body(customerId)).andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();

        String firstIban = JsonPath.read(first, "$.iban");
        String secondIban = JsonPath.read(second, "$.iban");
        String firstAccountId = JsonPath.read(first, "$.accountId");
        String secondAccountId = JsonPath.read(second, "$.accountId");

        assertThat(firstIban).isNotEqualTo(secondIban);
        assertThat(firstIban.substring(12)).isNotEqualTo(secondIban.substring(12));
        assertThat(firstAccountId).isNotEqualTo(secondAccountId);
    }

    @Test
    void locationHeaderPointsToTheCreatedAccount() throws Exception {
        MockHttpServletResponse created = postAccounts(body(newCustomer()))
                .andExpect(status().isCreated())
                .andReturn().getResponse();
        String createdJson = created.getContentAsString();
        String accountId = JsonPath.read(createdJson, "$.accountId");
        String location = created.getHeader("Location");

        assertThat(location).isEqualTo("/accounts/" + accountId);
        perform(get(location))
                .andExpect(status().isOk())
                .andExpect(content().string(createdJson));
    }

    // --- bad requests ---

    @Test
    void missingCustomerIdReturnsBadRequest() throws Exception {
        postAccounts("{}")
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(400));
    }

    @Test
    void nullCustomerIdReturnsBadRequest() throws Exception {
        postAccounts("{\"customerId\":null}")
                .andExpect(status().isBadRequest());
    }

    @Test
    void invalidUuidReturnsBadRequest() throws Exception {
        postAccounts("{\"customerId\":\"not-a-uuid\"}")
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(400));
    }

    @Test
    void malformedJsonReturnsBadRequest() throws Exception {
        postAccounts("{\"customerId\":")
                .andExpect(status().isBadRequest());
    }

    @Test
    void missingBodyReturnsBadRequest() throws Exception {
        perform(post("/accounts").contentType(MediaType.APPLICATION_JSON))
                .andExpect(status().isBadRequest());
    }

    @Test
    void nonJsonContentTypeReturnsUnsupportedMediaType() throws Exception {
        perform(post("/accounts").contentType(MediaType.TEXT_PLAIN).content("hello"))
                .andExpect(status().isUnsupportedMediaType());
    }

    // --- GET /accounts/{accountId} ---

    @Test
    void getExistingAccountReturnsOkWithAccountJson() throws Exception {
        UUID customerId = newCustomer();
        String created = postAccounts(body(customerId)).andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        String accountId = JsonPath.read(created, "$.accountId");
        String iban = JsonPath.read(created, "$.iban");

        perform(get("/accounts/{accountId}", accountId))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.*", hasSize(6)))
                .andExpect(jsonPath("$.accountId").value(accountId))
                .andExpect(jsonPath("$.customerId").value(customerId.toString()))
                .andExpect(jsonPath("$.iban").value(iban))
                .andExpect(jsonPath("$.currency").value("EUR"))
                .andExpect(jsonPath("$.status").value("ACTIVE"))
                .andExpect(content().string(containsString("\"balance\":0.00")));
    }

    @Test
    void getReturnsSameRepresentationAsPost() throws Exception {
        String created = postAccounts(body(newCustomer())).andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        String accountId = JsonPath.read(created, "$.accountId");

        String fetched = perform(get("/accounts/{accountId}", accountId))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();

        assertThat(fetched).isEqualTo(created);
    }

    @Test
    void getUnknownAccountReturnsNotFound() throws Exception {
        UUID unknownId = UUID.randomUUID();

        perform(get("/accounts/{accountId}", unknownId))
                .andExpect(status().isNotFound())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(404))
                .andExpect(jsonPath("$.title").value("Not Found"))
                .andExpect(jsonPath("$.detail").value("Account " + unknownId + " was not found"))
                .andExpect(jsonPath("$.trace").doesNotExist());
    }

    @Test
    void getWithInvalidUuidReturnsBadRequest() throws Exception {
        perform(get("/accounts/{accountId}", "not-a-uuid"))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(content().string(not(containsString("Exception"))));
    }

    @Test
    void errorResponseDoesNotExposeInternals() throws Exception {
        postAccounts("{\"customerId\":\"not-a-uuid\"}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.trace").doesNotExist())
                .andExpect(jsonPath("$.exception").doesNotExist())
                .andExpect(content().string(not(containsString("jackson"))))
                .andExpect(content().string(not(containsString("Exception"))));
    }

    // --- customer rules ---

    @Test
    void unknownAndBlockedCustomersGetTheSame422() throws Exception {
        String unknown = expectCustomerRejected(UUID.randomUUID());
        String blocked = expectCustomerRejected(
                TestCustomers.newBlockedCustomer(createCustomerService, customerRepository));

        assertThat(blocked).isEqualTo(unknown);
    }

    @Test
    void unblockedCustomerCanOpenAnAccount() throws Exception {
        UUID customerId = TestCustomers.newBlockedCustomer(createCustomerService, customerRepository);
        Customer customer = customerRepository.findById(customerId).orElseThrow();
        customer.unblock();
        customerRepository.save(customer);

        postAccounts(body(customerId)).andExpect(status().isCreated());
    }

    @Test
    void rejectedRequestUsesNoAccountNumber() throws Exception {
        long before = serialOf(openAccount());

        expectCustomerRejected(UUID.randomUUID());

        assertThat(serialOf(openAccount())).isEqualTo(before + 1);
    }

    private String expectCustomerRejected(UUID customerId) throws Exception {
        return postAccounts(body(customerId))
                .andExpect(status().is(422))
                .andExpect(header().doesNotExist("Location"))
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(422))
                .andExpect(jsonPath("$.detail").value("the customer does not exist or is not active"))
                .andExpect(content().string(not(containsString(customerId.toString()))))
                .andReturn().getResponse().getContentAsString();
    }

    private long serialOf(String accountId) {
        Account account = accountRepository.findById(UUID.fromString(accountId)).orElseThrow();
        return Long.parseLong(account.iban().value().substring(15));
    }

    // --- POST /accounts/{accountId}/deposits ---

    private String openAccount() throws Exception {
        String created = postAccounts(body(newCustomer())).andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return JsonPath.read(created, "$.accountId");
    }

    /** A new request with its own key. */
    private ResultActions postDeposit(Object accountId, String json) throws Exception {
        return postDeposit(accountId, UUID.randomUUID(), json);
    }

    private ResultActions postDeposit(Object accountId, Object key, String json) throws Exception {
        MockHttpServletRequestBuilder request = post("/accounts/{accountId}/deposits", accountId)
                .contentType(MediaType.APPLICATION_JSON).content(json);
        return perform(key == null ? request : request.header("Idempotency-Key", key));
    }

    private static String bodyOf(ResultActions response) throws Exception {
        return response.andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
    }

    private void expectBalance(String accountId, String balance) throws Exception {
        perform(get("/accounts/{accountId}", accountId))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("\"balance\":" + balance + ",")));
    }

    private void changeStoredAccount(String accountId, Consumer<Account> change) {
        Account account = accountRepository.findById(UUID.fromString(accountId)).orElseThrow();
        change.accept(account);
        accountRepository.save(account);
    }

    @Test
    void depositReturnsOkWithTheUpdatedAccount() throws Exception {
        String accountId = openAccount();

        String response = postDeposit(accountId, "{\"amount\":25.50,\"currency\":\"EUR\"}")
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.*", hasSize(6)))
                .andExpect(jsonPath("$.accountId").value(accountId))
                .andExpect(jsonPath("$.currency").value("EUR"))
                .andExpect(jsonPath("$.status").value("ACTIVE"))
                .andExpect(content().string(containsString("\"balance\":25.50,")))
                .andReturn().getResponse().getContentAsString();

        perform(get("/accounts/{accountId}", accountId))
                .andExpect(status().isOk())
                .andExpect(content().string(response));
    }

    @Test
    void depositsAddUp() throws Exception {
        String accountId = openAccount();

        postDeposit(accountId, "{\"amount\":10,\"currency\":\"EUR\"}").andExpect(status().isOk());
        postDeposit(accountId, "{\"amount\":0.01,\"currency\":\"EUR\"}").andExpect(status().isOk());

        expectBalance(accountId, "10.01");
    }

    @Test
    void largestAllowedAmountIsAccepted() throws Exception {
        String accountId = openAccount();

        postDeposit(accountId, "{\"amount\":999999999999.99,\"currency\":\"EUR\"}").andExpect(status().isOk());

        expectBalance(accountId, "999999999999.99");
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "{}",
            "{\"currency\":\"EUR\"}",
            "{\"amount\":null,\"currency\":\"EUR\"}",
            "{\"amount\":10.00}",
            "{\"amount\":10.00,\"currency\":null}",
            "{\"amount\":0,\"currency\":\"EUR\"}",
            "{\"amount\":-5.00,\"currency\":\"EUR\"}",
            "{\"amount\":10.005,\"currency\":\"EUR\"}",
            "{\"amount\":0.001,\"currency\":\"EUR\"}",
            "{\"amount\":1000000000000,\"currency\":\"EUR\"}",
            "{\"amount\":1e1000000,\"currency\":\"EUR\"}",
            "{\"amount\":\"abc\",\"currency\":\"EUR\"}",
            "{\"amount\":10.00,\"currency\":\"EURO\"}",
            "{\"amount\":"
    })
    void invalidDepositReturnsBadRequestAndKeepsTheBalance(String json) throws Exception {
        String accountId = openAccount();

        postDeposit(accountId, json)
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(content().string(not(containsString("Exception"))));

        expectBalance(accountId, "0.00");
    }

    @Test
    void depositWithInvalidAccountIdReturnsBadRequest() throws Exception {
        postDeposit("not-a-uuid", "{\"amount\":10.00,\"currency\":\"EUR\"}")
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON));
    }

    @Test
    void depositToUnknownAccountReturnsNotFound() throws Exception {
        UUID unknownId = UUID.randomUUID();

        postDeposit(unknownId, "{\"amount\":10.00,\"currency\":\"EUR\"}")
                .andExpect(status().isNotFound())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.detail").value("Account " + unknownId + " was not found"));
    }

    @Test
    void depositInOtherCurrencyReturnsUnprocessableContent() throws Exception {
        String accountId = openAccount();

        expectUnprocessable(postDeposit(accountId, "{\"amount\":10.00,\"currency\":\"USD\"}"),
                "currency mismatch: account is in EUR but amount is in USD");

        expectBalance(accountId, "0.00");
    }

    @Test
    void depositToFrozenAccountReturnsUnprocessableContent() throws Exception {
        String accountId = openAccount();
        changeStoredAccount(accountId, Account::freeze);

        expectUnprocessable(postDeposit(accountId, "{\"amount\":10.00,\"currency\":\"EUR\"}"),
                "cannot deposit: account is FROZEN");

        expectBalance(accountId, "0.00");
    }

    @Test
    void depositToClosedAccountReturnsUnprocessableContent() throws Exception {
        String accountId = openAccount();
        changeStoredAccount(accountId, Account::close);

        expectUnprocessable(postDeposit(accountId, "{\"amount\":10.00,\"currency\":\"EUR\"}"),
                "cannot deposit: account is CLOSED");

        expectBalance(accountId, "0.00");
    }

    // --- Idempotency-Key of deposits ---

    @Test
    void repeatedDepositGetsTheFirstAnswerAndAddsNoMoney() throws Exception {
        String accountId = openAccount();
        UUID key = UUID.randomUUID();
        String first = bodyOf(postDeposit(accountId, key, "{\"amount\":25.50,\"currency\":\"EUR\"}"));
        postDeposit(accountId, "{\"amount\":4.50,\"currency\":\"EUR\"}").andExpect(status().isOk());

        assertThat(first).contains("\"balance\":25.50,");
        assertThat(bodyOf(postDeposit(accountId, key, "{\"amount\":25.50,\"currency\":\"EUR\"}"))).isEqualTo(first);
        assertThat(bodyOf(postDeposit(accountId, key, "{\"amount\":25.5,\"currency\":\"EUR\"}"))).isEqualTo(first);
        expectBalance(accountId, "30.00");
    }

    @Test
    void repeatedDepositGetsTheFirstAnswerAfterTheAccountWasFrozenOrClosed() throws Exception {
        String accountId = openAccount();
        UUID key = UUID.randomUUID();
        String json = "{\"amount\":25.50,\"currency\":\"EUR\"}";
        String first = bodyOf(postDeposit(accountId, key, json));

        changeStoredAccount(accountId, account -> account.withdraw(account.balance()));
        changeStoredAccount(accountId, Account::freeze);
        assertThat(bodyOf(postDeposit(accountId, key, json))).isEqualTo(first);

        changeStoredAccount(accountId, Account::close);
        assertThat(bodyOf(postDeposit(accountId, key, json))).isEqualTo(first);

        perform(get("/accounts/{accountId}", accountId)).andExpect(jsonPath("$.status").value("CLOSED"));
        expectBalance(accountId, "0.00");
    }

    @Test
    void usedKeyWithOtherAmountOrCurrencyReturnsUnprocessableContent() throws Exception {
        String accountId = openAccount();
        UUID key = UUID.randomUUID();
        postDeposit(accountId, key, "{\"amount\":25.50,\"currency\":\"EUR\"}").andExpect(status().isOk());

        String detail = "the idempotency key was already used for a different deposit";
        expectUnprocessable(postDeposit(accountId, key, "{\"amount\":25.51,\"currency\":\"EUR\"}"), detail);
        expectUnprocessable(postDeposit(accountId, key, "{\"amount\":25.50,\"currency\":\"USD\"}"), detail);

        expectBalance(accountId, "25.50");
    }

    @Test
    void sameKeyCanBeUsedForAnotherAccount() throws Exception {
        String accountId = openAccount();
        String otherId = openAccount();
        UUID key = UUID.randomUUID();

        postDeposit(accountId, key, "{\"amount\":10.00,\"currency\":\"EUR\"}").andExpect(status().isOk());
        postDeposit(otherId, key, "{\"amount\":7.00,\"currency\":\"EUR\"}").andExpect(status().isOk());

        expectBalance(accountId, "10.00");
        expectBalance(otherId, "7.00");
    }

    @Test
    void keyOfARejectedDepositCanBeUsedAgain() throws Exception {
        String accountId = openAccount();
        UUID key = UUID.randomUUID();
        postDeposit(accountId, key, "{\"amount\":10.00,\"currency\":\"USD\"}").andExpect(status().is(422));

        postDeposit(accountId, key, "{\"amount\":20.00,\"currency\":\"EUR\"}").andExpect(status().isOk());

        expectBalance(accountId, "20.00");
    }

    @Test
    void missingOrInvalidKeyReturnsBadRequestAndKeepsTheBalance() throws Exception {
        String accountId = openAccount();

        postDeposit(accountId, null, "{\"amount\":10.00,\"currency\":\"EUR\"}")
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.detail", containsString("Idempotency-Key")));
        postDeposit(accountId, "not-a-uuid", "{\"amount\":10.00,\"currency\":\"EUR\"}")
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON));

        expectBalance(accountId, "0.00");
    }

    private static void expectUnprocessable(ResultActions response, String detail) throws Exception {
        response.andExpect(status().is(422))
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(422))
                .andExpect(jsonPath("$.detail").value(detail))
                .andExpect(jsonPath("$.trace").doesNotExist())
                .andExpect(content().string(not(containsString("Exception"))));
    }
}
