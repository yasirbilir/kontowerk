package de.kontower.kontower.account.api;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import de.kontower.kontower.account.application.DepositService;
import de.kontower.kontower.account.application.GetAccountService;
import de.kontower.kontower.account.application.GetTransferHistoryService;
import de.kontower.kontower.account.application.OpenAccountService;
import de.kontower.kontower.account.application.TransferService;
import de.kontower.kontower.account.infrastructure.persistence.InMemoryAccountRepository;
import de.kontower.kontower.account.infrastructure.persistence.InMemoryDepositRepository;
import de.kontower.kontower.account.infrastructure.persistence.InMemoryLedgerRepository;
import de.kontower.kontower.account.infrastructure.persistence.InMemoryTransferRepository;
import de.kontower.kontower.shared.application.ConcurrencyConflictException;
import de.kontower.kontower.shared.application.TransactionRunner;
import de.kontower.kontower.shared.exception.GlobalExceptionHandler;
import de.kontower.kontower.support.identity.TestCallers;
import java.time.Clock;
import java.util.UUID;
import java.util.function.Supplier;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.method.annotation.AuthenticationPrincipalArgumentResolver;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

/**
 * HTTP mapping of {@link ConcurrencyConflictException}. The in-memory profile never has a conflict,
 * so it is simulated by a {@link TransactionRunner} that always reports one.
 */
class AccountControllerConflictTest {

    private final InMemoryAccountRepository repository = new InMemoryAccountRepository();
    private final InMemoryTransferRepository transfers = new InMemoryTransferRepository();
    private final TransactionRunner conflicting = new ConflictingTransactionRunner();
    private final MockMvc mockMvc = MockMvcBuilders.standaloneSetup(new AccountController(
            new OpenAccountService(repository, customerId -> true, () -> null, conflicting),
            new GetAccountService(repository, conflicting),
            new DepositService(repository, new InMemoryDepositRepository(), new InMemoryLedgerRepository(), conflicting,
                    Clock.systemUTC()),
            new TransferService(repository, transfers, new InMemoryLedgerRepository(), conflicting, Clock.systemUTC()),
            new GetTransferHistoryService(repository, transfers, conflicting)))
            .setCustomArgumentResolvers(new AuthenticationPrincipalArgumentResolver())
            .setControllerAdvice(new GlobalExceptionHandler())
            .build();

    /** Without the security filters, which would normally do this. */
    @BeforeEach
    void logIn() {
        SecurityContextHolder.getContext().setAuthentication(
                new TestingAuthenticationToken(TestCallers.customer(UUID.randomUUID()), null));
    }

    @AfterEach
    void logOut() {
        SecurityContextHolder.clearContext();
    }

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
                .header("Idempotency-Key", UUID.randomUUID())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"amount\":10.00,\"currency\":\"EUR\"}")));
    }

    @Test
    void conflictOnTransferReturns409ProblemDetail() throws Exception {
        expectConflict(mockMvc.perform(post("/accounts/{accountId}/transfers", UUID.randomUUID())
                .header("Idempotency-Key", UUID.randomUUID())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"targetIban\":\"DE89370400440532013000\",\"amount\":10.00,\"currency\":\"EUR\"}")));
    }

    @Test
    void conflictOnTransferHistoryReturns409ProblemDetail() throws Exception {
        expectConflict(mockMvc.perform(get("/accounts/{accountId}/transfers", UUID.randomUUID())));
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
