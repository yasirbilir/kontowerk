package de.kontower.kontower.customer.api;

import static org.assertj.core.api.Assertions.assertThat;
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
import de.kontower.kontower.identity.application.TokenIssuer;
import de.kontower.kontower.identity.application.UserRepository;
import de.kontower.kontower.support.identity.TestLogins;
import java.time.LocalDate;
import java.util.UUID;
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

/** End-to-end MVC tests for the customer endpoints with the real Spring wiring of the default profile. */
@SpringBootTest
@AutoConfigureMockMvc
class CustomerControllerTest {

    private static final String UUID_PATTERN = "^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$";

    @Autowired
    private MockMvc mockMvc;

    private TestLogins logins;

    @Autowired
    void createLogins(UserRepository users, TokenIssuer tokenIssuer) {
        logins = new TestLogins(users, tokenIssuer);
    }

    /** As an employee, who may do everything except for transfers. */
    private ResultActions perform(MockHttpServletRequestBuilder request) throws Exception {
        return mockMvc.perform(request.with(logins.employee()));
    }

    private ResultActions postCustomers(String json) throws Exception {
        return perform(post("/customers").contentType(MediaType.APPLICATION_JSON).content(json));
    }

    private static String body(String firstName, String lastName, String dateOfBirth) {
        return "{\"firstName\":\"" + firstName + "\",\"lastName\":\"" + lastName
                + "\",\"dateOfBirth\":\"" + dateOfBirth + "\"}";
    }

    // --- POST /customers ---

    @Test
    void validRequestReturnsTheCreatedCustomer() throws Exception {
        postCustomers(body(" Ada ", "Lovelace", "1990-05-17"))
                .andExpect(status().isCreated())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.*", hasSize(6)))
                .andExpect(jsonPath("$.customerId", matchesPattern(UUID_PATTERN)))
                .andExpect(jsonPath("$.customerNumber", matchesPattern("^\\d{10}$")))
                .andExpect(jsonPath("$.firstName").value("Ada"))
                .andExpect(jsonPath("$.lastName").value("Lovelace"))
                .andExpect(jsonPath("$.dateOfBirth").value("1990-05-17"))
                .andExpect(jsonPath("$.status").value("ACTIVE"));
    }

    @Test
    void locationHeaderPointsToTheCreatedCustomer() throws Exception {
        MockHttpServletResponse created = postCustomers(body("Ada", "Lovelace", "1990-05-17"))
                .andExpect(status().isCreated())
                .andReturn().getResponse();
        String json = created.getContentAsString();
        String location = created.getHeader("Location");

        assertThat(location).isEqualTo("/customers/" + JsonPath.read(json, "$.customerId"));
        perform(get(location)).andExpect(status().isOk()).andExpect(content().string(json));
    }

    @Test
    void twoRequestsGetDifferentCustomerNumbers() throws Exception {
        String first = postCustomers(body("Ada", "Lovelace", "1990-05-17")).andReturn().getResponse().getContentAsString();
        String second = postCustomers(body("Ada", "Lovelace", "1990-05-17")).andReturn().getResponse().getContentAsString();

        assertThat(JsonPath.<String>read(first, "$.customerNumber"))
                .isNotEqualTo(JsonPath.<String>read(second, "$.customerNumber"));
    }

    /** Id, number and status are assigned by the system; values sent by a client have no effect. */
    @Test
    void clientCannotChooseIdNumberOrStatus() throws Exception {
        UUID chosenId = UUID.randomUUID();
        postCustomers("{\"firstName\":\"Ada\",\"lastName\":\"Lovelace\",\"dateOfBirth\":\"1990-05-17\","
                + "\"customerId\":\"" + chosenId + "\",\"customerNumber\":\"9999999999\",\"status\":\"BLOCKED\"}")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.customerId").value(not(chosenId.toString())))
                .andExpect(jsonPath("$.customerNumber").value(not("9999999999")))
                .andExpect(jsonPath("$.status").value("ACTIVE"));
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "{}",
            "{\"lastName\":\"Lovelace\",\"dateOfBirth\":\"1990-05-17\"}",
            "{\"firstName\":\"Ada\",\"dateOfBirth\":\"1990-05-17\"}",
            "{\"firstName\":\"Ada\",\"lastName\":\"Lovelace\"}",
            "{\"firstName\":\"  \",\"lastName\":\"Lovelace\",\"dateOfBirth\":\"1990-05-17\"}",
            "{\"firstName\":\"Ada\",\"lastName\":\"\",\"dateOfBirth\":\"1990-05-17\"}",
            "{\"firstName\":\"Ada\",\"lastName\":\"Lovelace\",\"dateOfBirth\":\"1990-02-30\"}",
            "{\"firstName\":\"Ada\",\"lastName\":\"Lovelace\",\"dateOfBirth\":\"17.05.1990\"}",
            "{\"firstName\":"})
    void invalidBodyReturnsBadRequest(String json) throws Exception {
        expectProblem(postCustomers(json), 400);
    }

    @Test
    void tooLongNameReturnsBadRequest() throws Exception {
        expectProblem(postCustomers(body("a".repeat(101), "Lovelace", "1990-05-17")), 400);
        expectProblem(postCustomers(body("Ada", "a".repeat(101), "1990-05-17")), 400);
    }

    /** Rules that only the domain checks; the answer must not repeat the rejected value. */
    @Test
    void dataRejectedByTheDomainReturnsBadRequestWithTheReason() throws Exception {
        String inTwoDays = LocalDate.now().plusDays(2).toString();
        expectProblem(postCustomers(body("Ada", "Lovelace", inTwoDays)), 400)
                .andExpect(jsonPath("$.detail").value("dateOfBirth must not be in the future"))
                .andExpect(content().string(not(containsString(inTwoDays))));
        expectProblem(postCustomers(body("Ada", "Lovelace", "0199-05-17")), 400)
                .andExpect(jsonPath("$.detail").value("dateOfBirth must not be before 1900-01-01"));
        expectProblem(postCustomers(body("A\\u0000da", "Lovelace", "1990-05-17")), 400)
                .andExpect(jsonPath("$.detail").value("firstName contains invalid characters"));
        expectProblem(postCustomers(body("Ada", "\\u2003", "1990-05-17")), 400);
    }

    @Test
    void nonJsonContentTypeReturnsUnsupportedMediaType() throws Exception {
        perform(post("/customers").contentType(MediaType.TEXT_PLAIN).content("hello"))
                .andExpect(status().isUnsupportedMediaType());
    }

    // --- GET /customers/{customerId} ---

    @Test
    void unknownCustomerReturnsNotFound() throws Exception {
        UUID unknownId = UUID.randomUUID();

        expectProblem(perform(get("/customers/{id}", unknownId)), 404)
                .andExpect(jsonPath("$.title").value("Not Found"))
                .andExpect(jsonPath("$.detail").value("Customer " + unknownId + " was not found"));
    }

    @Test
    void invalidUuidInThePathReturnsBadRequest() throws Exception {
        expectProblem(perform(get("/customers/not-a-uuid")), 400);
    }

    private static ResultActions expectProblem(ResultActions response, int status) throws Exception {
        return response.andExpect(status().is(status))
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(status))
                .andExpect(content().string(not(containsString("Exception"))));
    }
}
