package de.kontower.kontower.identity.api;

import static de.kontower.kontower.support.identity.TestLogins.bearer;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import de.kontower.kontower.customer.application.CustomerRepository;
import de.kontower.kontower.customer.domain.Customer;
import de.kontower.kontower.identity.application.UserRepository;
import de.kontower.kontower.identity.domain.Email;
import de.kontower.kontower.identity.domain.User;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.logging.LogLevel;
import org.springframework.boot.logging.LoggingSystem;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

/** Registration, login and use of the token over HTTP; run in the in-memory and in the PostgreSQL profile. */
@ExtendWith(OutputCaptureExtension.class)
abstract class LoginContract {

    private static final String PASSWORD = "correct horse battery";
    private static final String REFUSED = "email or password is wrong, or the user may not log in";
    private static final AtomicInteger CLIENTS = new AtomicInteger();

    @Autowired
    private MockMvc mockMvc;
    @Autowired
    private UserRepository users;
    @Autowired
    private CustomerRepository customers;
    @Autowired
    private LoggingSystem loggingSystem;

    /** Every test is a new client, so that failed logins of one test do not count in another. */
    private final String client = "198.51.100." + CLIENTS.incrementAndGet();
    private final String email = UUID.randomUUID() + "@example.de";
    private String customerId;

    @BeforeEach
    void register() throws Exception {
        String json = mockMvc.perform(post("/registrations").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"" + email + "\",\"password\":\"" + PASSWORD
                                + "\",\"firstName\":\"Ada\",\"lastName\":\"Lovelace\",\"dateOfBirth\":\"1990-05-17\"}"))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        customerId = JsonPath.read(json, "$.customerId");
    }

    private ResultActions login(String email, String password) throws Exception {
        return mockMvc.perform(post("/login").remoteAddress(client).contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"" + email + "\",\"password\":\"" + password + "\"}"));
    }

    private String token() throws Exception {
        return JsonPath.read(login(email, PASSWORD).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(), "$.accessToken");
    }

    private ResultActions getOwnData(String token) throws Exception {
        return mockMvc.perform(get("/customers/{id}", customerId).with(bearer(token)));
    }

    private static void expectProblem(ResultActions response, int status, String detail) throws Exception {
        response.andExpect(status().is(status))
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(status))
                .andExpect(jsonPath("$.detail").value(detail));
    }

    private void lockUser() {
        User user = users.findByEmail(new Email(email)).orElseThrow();
        user.lock();
        users.save(user);
    }

    private void blockCustomer() {
        Customer customer = customers.findById(UUID.fromString(customerId)).orElseThrow();
        customer.block();
        customers.save(customer);
    }

    @Test
    void registeredUserLogsInAndUsesTheToken() throws Exception {
        String json = login(" " + email.toUpperCase() + " ", PASSWORD)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.*", hasSize(3)))
                .andExpect(jsonPath("$.tokenType").value("Bearer"))
                .andExpect(jsonPath("$.expiresInSeconds").value(900))
                .andExpect(header().string("Cache-Control", containsString("no-store")))
                .andReturn().getResponse().getContentAsString();

        getOwnData(JsonPath.read(json, "$.accessToken"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.customerId").value(customerId))
                .andExpect(header().doesNotExist("Set-Cookie"));
    }

    @Test
    void everyReasonForARefusedLoginLooksTheSame() throws Exception {
        expectProblem(login(email, "wrong password"), 401, REFUSED);
        expectProblem(login(UUID.randomUUID() + "@example.de", PASSWORD), 401, REFUSED);
        expectProblem(login(email, "x".repeat(5000)), 401, REFUSED);
        blockCustomer();
        expectProblem(login(email, PASSWORD), 401, REFUSED);
    }

    @Test
    void lockedUserCannotLogInAndAnIssuedTokenStopsWorkingAtOnce() throws Exception {
        String token = token();
        getOwnData(token).andExpect(status().isOk());

        lockUser();

        expectProblem(getOwnData(token), 401, "a valid access token is required");
        expectProblem(login(email, PASSWORD), 401, REFUSED);
    }

    @Test
    void tokenOfABlockedCustomerStopsWorkingAtOnce() throws Exception {
        String token = token();

        blockCustomer();

        expectProblem(getOwnData(token), 401, "a valid access token is required");
    }

    @Test
    void sixthAttemptIsRefusedEvenWithTheCorrectPassword() throws Exception {
        for (int i = 0; i < 5; i++) {
            expectProblem(login(email, "wrong password"), 401, REFUSED);
        }

        ResultActions refused = login(email, PASSWORD);
        expectProblem(refused, 429, "too many failed login attempts");
        assertThat(Integer.parseInt(refused.andReturn().getResponse().getHeader("Retry-After"))).isBetween(1, 900);

        // The user is not locked: another client can still log in.
        mockMvc.perform(post("/login").remoteAddress("203.0.113.7").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"" + email + "\",\"password\":\"" + PASSWORD + "\"}"))
                .andExpect(status().isOk());
    }

    /** Otherwise the limit could be avoided by sending another address each time. */
    @Test
    void clientCannotAvoidTheLimitWithAForwardedHeader() throws Exception {
        for (int i = 0; i < 6; i++) {
            mockMvc.perform(post("/login").remoteAddress(client).header("X-Forwarded-For", "203.0.113." + i)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"email\":\"" + email + "\",\"password\":\"wrong password\"}"))
                    .andExpect(status().is(i < 5 ? 401 : 429));
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"{}", "{\"email\":\"ada@example.de\"}", "{\"password\":\"x\"}", "{\"email\":",
            "{\"email\":\"not an address\",\"password\":\"x\"}"})
    void invalidBodyReturnsBadRequest(String json) throws Exception {
        mockMvc.perform(post("/login").contentType(MediaType.APPLICATION_JSON).content(json))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON));
    }

    /** Also at debug level, where Spring logs request and response bodies. */
    @Test
    void logContainsNoPasswordTokenOrEmail(CapturedOutput output) throws Exception {
        String token;
        loggingSystem.setLogLevel("org.springframework.web", LogLevel.DEBUG);
        loggingSystem.setLogLevel("org.springframework.security", LogLevel.DEBUG);
        try {
            token = token();
            getOwnData(token).andExpect(status().isOk());
            getOwnData(token + "x").andExpect(status().isUnauthorized())
                    .andExpect(content().string(not(containsString(token))));
            login(email, "hunter2").andExpect(status().isUnauthorized());
        } finally {
            loggingSystem.setLogLevel("org.springframework.web", null);
            loggingSystem.setLogLevel("org.springframework.security", null);
        }

        assertThat(output.getAll()).contains("LoginRequest[hidden]", "LoginResponse[hidden]")
                .doesNotContain(PASSWORD, "hunter2", "{bcrypt}", email, token);
    }
}
