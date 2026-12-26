package de.kontower.kontower.account.api;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import de.kontower.kontower.account.application.ConcurrencyConflictException;
import de.kontower.kontower.account.application.DepositService;
import de.kontower.kontower.account.application.GetAccountService;
import de.kontower.kontower.account.application.OpenAccountService;
import de.kontower.kontower.account.application.TransactionRunner;
import de.kontower.kontower.account.infrastructure.persistence.InMemoryAccountRepository;
import java.util.UUID;
import java.util.function.Supplier;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

/**
 * HTTP mapping of {@link ConcurrencyConflictException}. The in-memory profile never has a conflict,
 * so it is simulated by a {@link TransactionRunner} that always reports one.
 */
class AccountControllerConflictTest {

    private final InMemoryAccountRepository repository = new InMemoryAccountRepository();
    private final TransactionRunner conflicting = new ConflictingTransactionRunner();
    private final MockMvc mockMvc = MockMvcBuilders.standaloneSetup(new AccountController(
            new OpenAccountService(repository, () -> null, conflicting),
            new GetAccountService(repository, conflicting),
            new DepositService(repository, conflicting))).build();

    @Test
    void conflictOnPostReturns409ProblemDetail() throws Exception {
        expectConflict(mockMvc.perform(post("/accounts")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"customerId\":\"" + UUID.randomUUID() + "\"}")));
    }

    @Test
    void conflictOnGetReturns409ProblemDetail() throws Exception {
        expectConflict(mockMvc.perform(get("/accounts/{accountId}", UUID.randomUUID())));
    }

    @Test
    void conflictOnDepositReturns409ProblemDetail() throws Exception {
        expectConflict(mockMvc.perform(post("/accounts/{accountId}/deposits", UUID.randomUUID())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"amount\":10.00,\"currency\":\"EUR\"}")));
    }

    private static void expectConflict(ResultActions response) throws Exception {
        response.andExpect(status().isConflict())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(409))
                .andExpect(jsonPath("$.title").value("Conflict"))
                .andExpect(jsonPath("$.detail").value("The account was changed by another request. Please retry."))
                .andExpect(content().string(not(containsString("version 7"))))
                .andExpect(content().string(not(containsString("Exception"))));
    }

    private static final class ConflictingTransactionRunner implements TransactionRunner {
        @Override
        public <T> T inTransaction(Supplier<T> work) {
            throw new ConcurrencyConflictException(new RuntimeException("stale row, version 7"));
        }

        @Override
        public <T> T inReadOnlyTransaction(Supplier<T> work) {
            throw new ConcurrencyConflictException(new RuntimeException("stale row, version 7"));
        }
    }
}
