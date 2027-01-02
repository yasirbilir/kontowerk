package de.kontower.kontower.identity.api;

import static de.kontower.kontower.support.identity.TestLogins.bearer;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import de.kontower.kontower.customer.application.CreateCustomerService;
import de.kontower.kontower.identity.application.TokenIssuer;
import de.kontower.kontower.identity.application.UserRepository;
import de.kontower.kontower.support.customer.TestCustomers;
import de.kontower.kontower.support.identity.TestLogins;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.ApplicationContext;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.mvc.method.RequestMappingInfo;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

/** Who may do what, over HTTP with real tokens; run in the in-memory and in the PostgreSQL profile. */
@ExtendWith(OutputCaptureExtension.class)
abstract class AuthorizationContract {

    private static final String WRONG_ROLE = "your role does not allow this operation";

    @Autowired
    private MockMvc mockMvc;
    @Autowired
    private ApplicationContext context;
    @Autowired
    private UserRepository users;
    @Autowired
    private TokenIssuer tokenIssuer;
    @Autowired
    private CreateCustomerService createCustomerService;
    @Autowired
    private RequestMappingHandlerMapping requestMappingHandlerMapping;

    private RequestPostProcessor employee;
    private RequestPostProcessor ada;
    private RequestPostProcessor grace;
    private UUID adaId;
    private UUID graceId;
    private String adasAccount;
    private String gracesIban;

    @BeforeEach
    void createUsersAndAccounts() throws Exception {
        TestLogins logins = new TestLogins(users, tokenIssuer);
        adaId = TestCustomers.newCustomer(createCustomerService);
        graceId = TestCustomers.newCustomer(createCustomerService);
        employee = logins.employee();
        ada = logins.customer(adaId);
        grace = logins.customer(graceId);
        adasAccount = JsonPath.read(bodyOf(openAccount(ada, adaId)), "$.accountId");
        gracesIban = JsonPath.read(bodyOf(openAccount(employee, graceId)), "$.iban");
        deposit(employee, adasAccount).andExpect(status().isOk());
    }

    private static String bodyOf(ResultActions created) throws Exception {
        return created.andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
    }

    private ResultActions send(MockHttpServletRequestBuilder request, String json) throws Exception {
        return mockMvc.perform(request.contentType(MediaType.APPLICATION_JSON).content(json));
    }

    private ResultActions openAccount(RequestPostProcessor user, UUID customerId) throws Exception {
        return send(post("/accounts").with(user), "{\"customerId\":\"" + customerId + "\"}");
    }

    private ResultActions deposit(RequestPostProcessor user, String accountId) throws Exception {
        return send(post("/accounts/{id}/deposits", accountId).with(user)
                .header("Idempotency-Key", UUID.randomUUID()), "{\"amount\":100.00,\"currency\":\"EUR\"}");
    }

    private ResultActions transfer(RequestPostProcessor user, UUID key) throws Exception {
        return send(post("/accounts/{id}/transfers", adasAccount).with(user).header("Idempotency-Key", key),
                "{\"targetIban\":\"" + gracesIban + "\",\"amount\":10.00,\"currency\":\"EUR\"}");
    }

    private static void expectProblem(ResultActions response, int status, String detail) throws Exception {
        response.andExpect(status().is(status))
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(status))
                .andExpect(jsonPath("$.detail").value(detail));
    }

    // --- without a login ---

    /** Goes through all endpoints of the application, so a new one cannot be open by mistake. */
    @Test
    void everyEndpointExceptRegistrationAndLoginNeedsAToken() throws Exception {
        Set<String> open = new TreeSet<>();
        int endpoints = 0;
        for (Map.Entry<RequestMappingInfo, HandlerMethod> entry
                : requestMappingHandlerMapping.getHandlerMethods().entrySet()) {
            if (!entry.getValue().getBeanType().getName().startsWith("de.kontower")) {
                continue;
            }
            for (String pattern : entry.getKey().getPatternValues()) {
                for (RequestMethod method : entry.getKey().getMethodsCondition().getMethods()) {
                    endpoints++;
                    String path = pattern.replaceAll("\\{[^}]+}", UUID.randomUUID().toString());
                    int status = mockMvc.perform(request(HttpMethod.valueOf(method.name()), path))
                            .andReturn().getResponse().getStatus();
                    if (status != 401) {
                        open.add(method + " " + pattern);
                    }
                }
            }
        }

        assertThat(endpoints).isGreaterThanOrEqualTo(9);
        assertThat(open).containsExactly("POST /login", "POST /registrations");
    }

    @Test
    void missingAndInvalidTokensGetTheSameAnswer() throws Exception {
        String detail = "a valid access token is required";
        expectProblem(mockMvc.perform(get("/accounts/{id}", adasAccount))
                .andExpect(header().string("WWW-Authenticate", "Bearer")), 401, detail);
        expectProblem(mockMvc.perform(get("/accounts/{id}", adasAccount).with(bearer("abc"))), 401, detail);
        // Correctly signed, but the user does not exist.
        expectProblem(mockMvc.perform(get("/accounts/{id}", adasAccount)
                .with(bearer(tokenIssuer.issue(UUID.randomUUID()).value()))), 401, detail);
        // Unknown paths do not reveal that they do not exist.
        expectProblem(mockMvc.perform(get("/unknown")), 401, detail);
    }

    /** Spring Boot would otherwise create a user with a generated password and write it to the log. */
    @Test
    void thereIsNoDefaultUser() {
        assertThat(context.getBeansOfType(UserDetailsService.class)).isEmpty();
    }

    // --- customers ---

    @Test
    void onlyEmployeesCreateCustomers() throws Exception {
        String json = "{\"firstName\":\"Alan\",\"lastName\":\"Turing\",\"dateOfBirth\":\"1990-06-23\"}";

        send(post("/customers").with(employee), json).andExpect(status().isCreated());
        expectProblem(send(post("/customers").with(ada), json), 403, WRONG_ROLE);
    }

    @Test
    void customersSeeOnlyThemselves() throws Exception {
        mockMvc.perform(get("/customers/{id}", adaId).with(ada)).andExpect(status().isOk());
        mockMvc.perform(get("/customers/{id}", adaId).with(employee)).andExpect(status().isOk());
        expectProblem(mockMvc.perform(get("/customers/{id}", graceId).with(ada)),
                404, "Customer " + graceId + " was not found");
    }

    // --- accounts ---

    @Test
    void customersOpenAccountsOnlyForThemselves() throws Exception {
        openAccount(ada, adaId).andExpect(status().isCreated());
        openAccount(employee, adaId).andExpect(status().isCreated());

        String detail = "the customer does not exist or is not active";
        expectProblem(openAccount(ada, graceId), 422, detail);
        expectProblem(openAccount(ada, UUID.randomUUID()), 422, detail);
    }

    @Test
    void accountAndHistoryAreVisibleOnlyForTheOwnerAndEmployees() throws Exception {
        for (String path : new String[] {"/accounts/" + adasAccount, "/accounts/" + adasAccount + "/transfers"}) {
            mockMvc.perform(get(path).with(ada)).andExpect(status().isOk());
            mockMvc.perform(get(path).with(employee)).andExpect(status().isOk());
            expectProblem(mockMvc.perform(get(path).with(grace)), 404, "Account " + adasAccount + " was not found");
        }
    }

    @Test
    void onlyEmployeesDeposit() throws Exception {
        deposit(employee, adasAccount).andExpect(status().isOk());
        expectProblem(deposit(ada, adasAccount), 403, WRONG_ROLE);

        mockMvc.perform(get("/accounts/{id}", adasAccount).with(ada)).andExpect(jsonPath("$.balance").value(200.00));
    }

    @Test
    void onlyTheOwnerTransfers() throws Exception {
        UUID key = UUID.randomUUID();
        expectProblem(transfer(employee, key), 403, WRONG_ROLE);
        expectProblem(transfer(grace, key), 404, "Account " + adasAccount + " was not found");
        mockMvc.perform(get("/accounts/{id}", adasAccount).with(ada)).andExpect(jsonPath("$.balance").value(100.00));

        transfer(ada, key).andExpect(status().isCreated());

        // Also with the key of an existing transfer.
        expectProblem(transfer(grace, key), 404, "Account " + adasAccount + " was not found");
        mockMvc.perform(get("/accounts/{id}", adasAccount).with(ada)).andExpect(jsonPath("$.balance").value(90.00));
    }
}
