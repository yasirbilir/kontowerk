package de.kontower.kontower.identity.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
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
import de.kontower.kontower.identity.application.CustomerRegistration;
import de.kontower.kontower.identity.application.EmailAlreadyUsedException;
import de.kontower.kontower.identity.application.PasswordHasher;
import de.kontower.kontower.identity.application.RegisterCustomerUserService;
import de.kontower.kontower.identity.application.TokenIssuer;
import de.kontower.kontower.identity.application.UserRepository;
import de.kontower.kontower.identity.domain.Email;
import de.kontower.kontower.identity.domain.RawPassword;
import de.kontower.kontower.identity.domain.Role;
import de.kontower.kontower.identity.domain.User;
import de.kontower.kontower.shared.application.TransactionRunner;
import de.kontower.kontower.support.identity.TestLogins;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.logging.LogLevel;
import org.springframework.boot.logging.LoggingSystem;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

/** Registration over HTTP with everything behind it; run in the in-memory and in the PostgreSQL profile. */
@ExtendWith(OutputCaptureExtension.class)
abstract class RegistrationContract {

    private static final String PASSWORD = "correct horse battery";
    private static final LocalDate BORN = LocalDate.of(1990, 5, 17);

    @Autowired
    private MockMvc mockMvc;
    @Autowired
    private UserRepository users;
    @Autowired
    private CustomerRepository customers;
    @Autowired
    private CustomerRegistration customerRegistration;
    @Autowired
    private PasswordHasher passwordHasher;
    @Autowired
    private TransactionRunner transactionRunner;
    @Autowired
    private TokenIssuer tokenIssuer;
    @Autowired
    private LoggingSystem loggingSystem;

    private static String newEmail() {
        return UUID.randomUUID() + "@example.de";
    }

    private static String body(String email, String password, String firstName, String lastName, String dateOfBirth) {
        return "{\"email\":\"" + email + "\",\"password\":\"" + password + "\",\"firstName\":\"" + firstName
                + "\",\"lastName\":\"" + lastName + "\",\"dateOfBirth\":\"" + dateOfBirth + "\"}";
    }

    private static String body(String email) {
        return body(email, PASSWORD, "Ada", "Lovelace", "1990-05-17");
    }

    private ResultActions register(String json) throws Exception {
        return mockMvc.perform(post("/registrations").contentType(MediaType.APPLICATION_JSON).content(json));
    }

    private static ResultActions expectProblem(ResultActions response, int status) throws Exception {
        return response.andExpect(status().is(status))
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(status))
                .andExpect(content().string(not(containsString("Exception"))));
    }

    // --- success ---

    @Test
    void registrationCreatesACustomerAndAUser() throws Exception {
        String email = newEmail();

        String json = register(body(" " + email.toUpperCase() + " "))
                .andExpect(status().isCreated())
                .andExpect(header().doesNotExist("Location"))
                .andExpect(jsonPath("$.*", hasSize(5)))
                .andExpect(jsonPath("$.email").value(email))
                .andExpect(jsonPath("$.role").value("CUSTOMER"))
                .andExpect(jsonPath("$.status").value("ACTIVE"))
                .andExpect(content().string(not(containsString(PASSWORD))))
                .andExpect(content().string(not(containsString("bcrypt"))))
                .andReturn().getResponse().getContentAsString();

        User user = users.findByEmail(new Email(email)).orElseThrow();
        assertThat(user.id()).hasToString(JsonPath.<String>read(json, "$.userId"));
        assertThat(user.passwordHash().value()).startsWith("{bcrypt}").doesNotContain(PASSWORD);
        String customerId = JsonPath.read(json, "$.customerId");
        assertThat(user.customerId().orElseThrow()).hasToString(customerId);
        mockMvc.perform(get("/customers/{id}", customerId).with(new TestLogins(users, tokenIssuer).employee()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.firstName").value("Ada"))
                .andExpect(jsonPath("$.lastName").value("Lovelace"))
                .andExpect(jsonPath("$.dateOfBirth").value("1990-05-17"));
    }

    /** Role, status and ids are assigned by the application; values sent by a client have no effect. */
    @Test
    void clientCannotChooseRoleStatusOrCustomer() throws Exception {
        String email = newEmail();
        UUID chosen = UUID.randomUUID();

        register(body(email).replace("{", "{\"role\":\"EMPLOYEE\",\"status\":\"LOCKED\",\"customerId\":\"" + chosen
                + "\",\"userId\":\"" + chosen + "\","))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.role").value("CUSTOMER"))
                .andExpect(jsonPath("$.status").value("ACTIVE"))
                .andExpect(content().string(not(containsString(chosen.toString()))));

        assertThat(users.findByEmail(new Email(email)).orElseThrow().role()).isEqualTo(Role.CUSTOMER);
    }

    // --- rejected requests ---

    @ParameterizedTest
    @ValueSource(strings = {"email", "password", "firstName", "lastName", "dateOfBirth"})
    void everyFieldIsRequired(String field) throws Exception {
        String complete = body(newEmail());
        expectProblem(register(complete.replace("\"" + field + "\"", "\"other\"")), 400);
        expectProblem(register(complete.replaceAll("\"" + field + "\":\"[^\"]*\"", "\"" + field + "\":null")), 400);
    }

    @ParameterizedTest
    @CsvSource({
            "jörg@example.de, correct horse battery, Ada,    L, 1990-05-17, email is not a valid address",
            "VALID,           short,                 Ada,    L, 1990-05-17, password must have at least 12 characters",
            "VALID,           correct horse battery, '  ',   L, 1990-05-17, firstName",
            "VALID,           correct horse battery, Ada,   '', 1990-05-17, lastName",
            "VALID,           correct horse battery, Ada,    L, 1899-12-31, dateOfBirth must not be before 1900-01-01"})
    void invalidValuesReturnBadRequestWithTheReason(String email, String password, String firstName, String lastName,
            String dateOfBirth, String reason) throws Exception {
        String address = email.equals("VALID") ? newEmail() : email;

        expectProblem(register(body(address, password, firstName, lastName, dateOfBirth)), 400)
                .andExpect(jsonPath("$.detail", containsString(reason)))
                .andExpect(content().string(not(containsString(address))));

        if (email.equals("VALID")) {
            assertThat(users.findByEmail(new Email(address))).isEmpty();
        }
    }

    @Test
    void passwordLongerThan72BytesReturnsBadRequest() throws Exception {
        expectProblem(register(body(newEmail(), "ü".repeat(37), "Ada", "L", "1990-05-17")), 400)
                .andExpect(jsonPath("$.detail").value("password must not be longer than 72 bytes in UTF-8"));
    }

    @Test
    void usedEmailReturnsUnprocessableContentInEverySpelling() throws Exception {
        String email = newEmail();
        register(body(email)).andExpect(status().isCreated());
        User before = users.findByEmail(new Email(email)).orElseThrow();

        expectProblem(register(body(email.toUpperCase())), 422)
                .andExpect(jsonPath("$.detail").value("the email address is already used"))
                .andExpect(content().string(not(containsString(email))));

        assertThat(users.findByEmail(new Email(email))).contains(before);
    }

    // --- one transaction ---

    /** Runs the use case with the real ports, except for the given repository, and remembers the customer. */
    private void registerWith(UserRepository repository, String email, AtomicReference<UUID> customerId) {
        CustomerRegistration remembering = (firstName, lastName, dateOfBirth) -> {
            customerId.set(customerRegistration.registerCustomer(firstName, lastName, dateOfBirth));
            assertThat(customers.findById(customerId.get())).isPresent();
            return customerId.get();
        };
        new RegisterCustomerUserService(repository, remembering, passwordHasher, transactionRunner)
                .register(new Email(email), new RawPassword(PASSWORD), "Ada", "Lovelace", BORN);
    }

    @Test
    void failureAfterBothWereSavedRemovesCustomerAndUser() {
        String email = newEmail();
        AtomicReference<UUID> customerId = new AtomicReference<>();
        UserRepository failing = new UserRepository() {
            @Override
            public void save(User user) {
                users.save(user);
                throw new IllegalStateException("later step failed");
            }

            @Override
            public boolean saveFirstEmployee(User employee) {
                throw new AssertionError("not needed");
            }

            @Override
            public Optional<User> findById(UUID id) {
                return users.findById(id);
            }

            @Override
            public Optional<User> findByEmail(Email address) {
                return users.findByEmail(address);
            }
        };

        assertThatThrownBy(() -> registerWith(failing, email, customerId)).hasMessage("later step failed");

        assertThat(users.findByEmail(new Email(email))).isEmpty();
        assertThat(customers.findById(customerId.get())).isEmpty();
    }

    /** Another registration can finish between the check and the save. Then the save must notice it. */
    @Test
    void emailUsedAfterTheCheckRemovesTheCustomer(CapturedOutput output) {
        String email = newEmail();
        registerWith(users, email, new AtomicReference<>());
        AtomicReference<UUID> customerId = new AtomicReference<>();
        UserRepository seesNoOther = new UserRepository() {
            @Override
            public void save(User user) {
                users.save(user);
            }

            @Override
            public boolean saveFirstEmployee(User employee) {
                throw new AssertionError("not needed");
            }

            @Override
            public Optional<User> findById(UUID id) {
                return users.findById(id);
            }

            @Override
            public Optional<User> findByEmail(Email address) {
                return Optional.empty();
            }
        };

        assertThatThrownBy(() -> registerWith(seesNoOther, email, customerId))
                .isInstanceOf(EmailAlreadyUsedException.class);

        assertThat(customers.findById(customerId.get())).isEmpty();
        // Without the setting in application-postgres.properties, PostgreSQL's message names the address.
        assertThat(output.getAll()).doesNotContain(email);
    }

    @Test
    void onlyOneOfManySimultaneousRegistrationsWithTheSameEmailSucceeds() throws Exception {
        int threads = 6;
        String json = body(newEmail());
        CountDownLatch start = new CountDownLatch(1);
        List<Integer> statuses = new ArrayList<>();

        try (ExecutorService pool = Executors.newFixedThreadPool(threads)) {
            List<Future<Integer>> results = new ArrayList<>();
            for (int i = 0; i < threads; i++) {
                results.add(pool.submit(() -> {
                    start.await();
                    return register(json).andReturn().getResponse().getStatus();
                }));
            }
            start.countDown();
            for (Future<Integer> result : results) {
                statuses.add(result.get());
            }
        }

        assertThat(statuses).containsExactlyInAnyOrder(201, 422, 422, 422, 422, 422);
    }

    // --- nothing sensitive in the log ---

    /** Also at debug level, where Spring logs request and response bodies. */
    @Test
    void logContainsNoPasswordHashOrEmail(CapturedOutput output) throws Exception {
        String email = newEmail();
        loggingSystem.setLogLevel("org.springframework.web", LogLevel.DEBUG);
        try {
            register(body(email)).andExpect(status().isCreated());
            register(body(email)).andExpect(status().is(422));
            register(body(email, "hunter2", "Ada", "L", "1990-05-17")).andExpect(status().isBadRequest());
            register(body(email).replace("\"firstName\"", "\"other\"")).andExpect(status().isBadRequest());
        } finally {
            loggingSystem.setLogLevel("org.springframework.web", null);
        }

        assertThat(output.getAll()).contains("RegistrationRequest[hidden]", "RegistrationResponse[userId=")
                .doesNotContain(PASSWORD, "hunter2", "{bcrypt}", email);
    }

    @Test
    void malformedJsonDoesNotPutThePasswordIntoLogOrResponse(CapturedOutput output) throws Exception {
        expectProblem(register("{\"email\":\"ada@example.de\",\"password\":hunter2hunter2}"), 400)
                .andExpect(content().string(not(containsString("hunter2"))));

        assertThat(output.getAll()).doesNotContain("hunter2");
    }
}
