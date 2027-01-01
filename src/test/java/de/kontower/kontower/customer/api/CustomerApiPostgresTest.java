package de.kontower.kontower.customer.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import de.kontower.kontower.identity.application.TokenIssuer;
import de.kontower.kontower.identity.application.UserRepository;
import de.kontower.kontower.support.identity.TestLogins;
import de.kontower.kontower.support.postgres.PostgresIntegrationTest;
import java.time.LocalDate;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/** The customer endpoints in the {@code postgres} profile. */
@PostgresIntegrationTest
class CustomerApiPostgresTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcClient jdbc;

    private TestLogins logins;

    @Autowired
    void createLogins(UserRepository users, TokenIssuer tokenIssuer) {
        logins = new TestLogins(users, tokenIssuer);
    }

    /** As an employee, who may do everything except for transfers. */
    private ResultActions perform(MockHttpServletRequestBuilder request) throws Exception {
        return mockMvc.perform(request.with(logins.employee()));
    }

    @Test
    void customerCreatedViaPostIsStoredInPostgresAndReadableViaGet() throws Exception {
        String created = perform(post("/customers")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"firstName\":\"Ada\",\"lastName\":\"Lovelace\",\"dateOfBirth\":\"1990-05-17\"}"))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        String id = JsonPath.read(created, "$.customerId");

        perform(get("/customers/{id}", id))
                .andExpect(status().isOk())
                .andExpect(content().string(created));

        Map<String, Object> row = jdbc.sql("""
                        SELECT customer_number, first_name, last_name, date_of_birth::text AS born, status, version
                        FROM customer WHERE id = ?""")
                .param(UUID.fromString(id))
                .query()
                .singleRow();
        assertThat(row.get("customer_number")).isEqualTo(JsonPath.read(created, "$.customerNumber"));
        assertThat(row.get("first_name")).isEqualTo("Ada");
        assertThat(row.get("last_name")).isEqualTo("Lovelace");
        assertThat(row.get("born")).isEqualTo(LocalDate.of(1990, 5, 17).toString());
        assertThat(row.get("status")).isEqualTo("ACTIVE");
        assertThat(row.get("version")).isEqualTo(0L);
    }

    @Test
    void unknownCustomerReturns404() throws Exception {
        perform(get("/customers/{id}", UUID.randomUUID())).andExpect(status().isNotFound());
    }
}
