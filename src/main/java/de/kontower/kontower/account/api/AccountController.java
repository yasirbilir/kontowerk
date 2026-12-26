package de.kontower.kontower.account.api;

import de.kontower.kontower.account.api.request.DepositRequest;
import de.kontower.kontower.account.api.request.OpenAccountRequest;
import de.kontower.kontower.account.api.response.AccountResponse;
import de.kontower.kontower.account.application.AccountNotFoundException;
import de.kontower.kontower.account.application.ConcurrencyConflictException;
import de.kontower.kontower.account.application.DepositService;
import de.kontower.kontower.account.application.GetAccountService;
import de.kontower.kontower.account.application.OpenAccountService;
import de.kontower.kontower.account.domain.Account;
import de.kontower.kontower.account.domain.AccountNotActiveException;
import de.kontower.kontower.account.domain.CurrencyMismatchException;
import de.kontower.kontower.account.domain.Money;
import jakarta.validation.Valid;
import java.net.URI;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * REST entry point of the account module. Translates HTTP to use-case calls; contains no business rules.
 */
@RestController
@RequestMapping("/accounts")
public class AccountController {

    private final OpenAccountService openAccountService;
    private final GetAccountService getAccountService;
    private final DepositService depositService;

    public AccountController(OpenAccountService openAccountService, GetAccountService getAccountService,
            DepositService depositService) {
        this.openAccountService = openAccountService;
        this.getAccountService = getAccountService;
        this.depositService = depositService;
    }

    @PostMapping
    public ResponseEntity<AccountResponse> openAccount(@Valid @RequestBody OpenAccountRequest request) {
        Account account = openAccountService.openAccount(request.customerId());
        return ResponseEntity.created(URI.create("/accounts/" + account.id()))
                .body(AccountResponse.from(account));
    }

    @GetMapping("/{accountId}")
    public ResponseEntity<AccountResponse> getAccount(@PathVariable UUID accountId) {
        Account account = getAccountService.getAccount(accountId);
        return ResponseEntity.ok(AccountResponse.from(account));
    }

    @PostMapping("/{accountId}/deposits")
    public ResponseEntity<AccountResponse> deposit(
            @PathVariable UUID accountId, @Valid @RequestBody DepositRequest request) {
        Account account = depositService.deposit(accountId, Money.of(request.amount(), request.currency()));
        return ResponseEntity.ok(AccountResponse.from(account));
    }

    /** Maps the use case's "not found" outcome to a 404 problem detail; scoped to this controller. */
    @ExceptionHandler(AccountNotFoundException.class)
    ProblemDetail handleAccountNotFound(AccountNotFoundException exception) {
        return ProblemDetail.forStatusAndDetail(
                HttpStatus.NOT_FOUND, "Account " + exception.accountId() + " was not found");
    }

    /** Maps a conflict with a concurrent request to a 409 problem detail; nothing was stored. */
    @ExceptionHandler(ConcurrencyConflictException.class)
    ProblemDetail handleConcurrencyConflict() {
        return ProblemDetail.forStatusAndDetail(
                HttpStatus.CONFLICT, "The account was changed by another request. Please retry.");
    }

    /** Maps a valid request that the account's business rules reject to a 422 problem detail. */
    @ExceptionHandler({AccountNotActiveException.class, CurrencyMismatchException.class})
    ProblemDetail handleRejectedByAccount(RuntimeException exception) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.UNPROCESSABLE_CONTENT, exception.getMessage());
    }
}
