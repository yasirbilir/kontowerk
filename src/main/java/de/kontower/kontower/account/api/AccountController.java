package de.kontower.kontower.account.api;

import de.kontower.kontower.account.api.request.DepositRequest;
import de.kontower.kontower.account.api.request.OpenAccountRequest;
import de.kontower.kontower.account.api.request.TransferRequest;
import de.kontower.kontower.account.api.response.AccountResponse;
import de.kontower.kontower.account.api.response.TransferResponse;
import de.kontower.kontower.account.application.AccountNotFoundException;
import de.kontower.kontower.account.application.ConcurrencyConflictException;
import de.kontower.kontower.account.application.DepositService;
import de.kontower.kontower.account.application.GetAccountService;
import de.kontower.kontower.account.application.GetTransferHistoryService;
import de.kontower.kontower.account.application.IdempotencyKeyReusedException;
import de.kontower.kontower.account.application.OpenAccountService;
import de.kontower.kontower.account.application.TransferService;
import de.kontower.kontower.account.domain.Account;
import de.kontower.kontower.account.domain.AccountNotActiveException;
import de.kontower.kontower.account.domain.CurrencyMismatchException;
import de.kontower.kontower.account.domain.Iban;
import de.kontower.kontower.account.domain.InsufficientFundsException;
import de.kontower.kontower.account.domain.Money;
import de.kontower.kontower.account.domain.SameAccountTransferException;
import de.kontower.kontower.account.domain.TargetAccountUnavailableException;
import de.kontower.kontower.account.domain.Transfer;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import java.net.URI;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

/**
 * REST entry point of the account module. Translates HTTP to use-case calls; contains no business rules.
 */
@RestController
@RequestMapping("/accounts")
public class AccountController {

    private final OpenAccountService openAccountService;
    private final GetAccountService getAccountService;
    private final DepositService depositService;
    private final TransferService transferService;
    private final GetTransferHistoryService getTransferHistoryService;

    public AccountController(OpenAccountService openAccountService, GetAccountService getAccountService,
            DepositService depositService, TransferService transferService,
            GetTransferHistoryService getTransferHistoryService) {
        this.openAccountService = openAccountService;
        this.getAccountService = getAccountService;
        this.depositService = depositService;
        this.transferService = transferService;
        this.getTransferHistoryService = getTransferHistoryService;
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

    /** A repeated request with the same key gets the same answer; the money moves only once. */
    @PostMapping("/{accountId}/transfers")
    public ResponseEntity<TransferResponse> transfer(
            @PathVariable UUID accountId,
            @RequestHeader("Idempotency-Key") UUID idempotencyKey,
            @Valid @RequestBody TransferRequest request) {
        Transfer transfer = transferService.transfer(accountId, parseTargetIban(request.targetIban()),
                Money.of(request.amount(), request.currency()), idempotencyKey);
        return ResponseEntity.status(HttpStatus.CREATED).body(TransferResponse.from(transfer, accountId));
    }

    /** The upper limit of {@code page} keeps the row offset within the range of an {@code int}. */
    @GetMapping("/{accountId}/transfers")
    public List<TransferResponse> getTransferHistory(
            @PathVariable UUID accountId,
            @RequestParam(defaultValue = "0") @Min(0) @Max(1_000_000) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        return getTransferHistoryService.getHistory(accountId, page, size).stream()
                .map(transfer -> TransferResponse.from(transfer, accountId))
                .toList();
    }

    private static Iban parseTargetIban(String value) {
        try {
            return Iban.of(value);
        } catch (IllegalArgumentException e) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST, "targetIban is not a valid German IBAN", e);
        }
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

    /**
     * Maps a valid request that a business rule rejects to a 422 problem detail. The messages of
     * these exceptions are written for clients and contain no balance and nothing about the target.
     */
    @ExceptionHandler({AccountNotActiveException.class, CurrencyMismatchException.class,
            InsufficientFundsException.class, SameAccountTransferException.class,
            TargetAccountUnavailableException.class, IdempotencyKeyReusedException.class})
    ProblemDetail handleRejectedByRule(RuntimeException exception) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.UNPROCESSABLE_CONTENT, exception.getMessage());
    }
}
