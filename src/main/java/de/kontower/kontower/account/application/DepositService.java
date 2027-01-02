package de.kontower.kontower.account.application;

import de.kontower.kontower.account.domain.Account;
import de.kontower.kontower.account.domain.Deposit;
import de.kontower.kontower.account.domain.LedgerTransaction;
import de.kontower.kontower.account.domain.Money;
import de.kontower.kontower.shared.application.Caller;
import de.kontower.kontower.shared.application.ConcurrencyConflictException;
import de.kontower.kontower.shared.application.TransactionRunner;
import java.time.Clock;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * Use case: deposit money into an existing account.
 * <p>
 * The new balance, the {@link Deposit} and its {@link LedgerTransaction} are stored in one read-write
 * transaction of the {@link TransactionRunner}: either all three or nothing. With a database, a concurrent change to the same
 * account is detected instead of being overwritten.
 * <p>
 * <b>Repeated requests.</b> The client sends an idempotency key, as for {@link TransferService}. If the
 * account already received a deposit with that key, this deposit is returned, no money is added and nothing
 * is posted to the ledger.
 */
public class DepositService {

    private final AccountRepository accountRepository;
    private final DepositRepository depositRepository;
    private final LedgerRepository ledgerRepository;
    private final TransactionRunner transactionRunner;
    private final Clock clock;

    public DepositService(AccountRepository accountRepository, DepositRepository depositRepository,
            LedgerRepository ledgerRepository, TransactionRunner transactionRunner, Clock clock) {
        this.accountRepository = Objects.requireNonNull(accountRepository, "accountRepository must not be null");
        this.depositRepository = Objects.requireNonNull(depositRepository, "depositRepository must not be null");
        this.ledgerRepository = Objects.requireNonNull(ledgerRepository, "ledgerRepository must not be null");
        this.transactionRunner = Objects.requireNonNull(transactionRunner, "transactionRunner must not be null");
        this.clock = Objects.requireNonNull(clock, "clock must not be null");
    }

    /**
     * Adds {@code amount} to the balance and returns the stored deposit, or the earlier deposit if this
     * is a repeated request. The account itself enforces the deposit rules, see {@link Account#deposit};
     * if it rejects the deposit, nothing is stored and the key can be used again.
     *
     * @param caller who started the deposit; the controller allows only employees. The ledger records the user.
     * @throws NullPointerException          if an argument is null
     * @throws AccountNotFoundException      if no account with this id exists
     * @throws IdempotencyKeyReusedException if the key was already used for another deposit into this account
     * @throws ConcurrencyConflictException  if the account was changed concurrently; the same request can
     *                                       be sent again with the same key
     */
    public DepositResult deposit(Caller caller, UUID accountId, Money amount, UUID idempotencyKey) {
        Objects.requireNonNull(caller, "caller must not be null");
        Objects.requireNonNull(accountId, "accountId must not be null");
        Objects.requireNonNull(amount, "amount must not be null");
        Objects.requireNonNull(idempotencyKey, "idempotencyKey must not be null");

        try {
            return transactionRunner.inTransaction(
                    () -> findOrMakeDeposit(caller, accountId, amount, idempotencyKey));
        } catch (ConcurrencyConflictException conflict) {
            // The same request may have won. Its deposit is only visible in a new transaction.
            return transactionRunner.inReadOnlyTransaction(
                            () -> findEarlierDeposit(accountId, amount, idempotencyKey)
                                    .map(earlier -> new DepositResult(findAccount(accountId), earlier)))
                    .orElseThrow(() -> conflict);
        }
    }

    private DepositResult findOrMakeDeposit(Caller caller, UUID accountId, Money amount, UUID idempotencyKey) {
        // The account must be read before the key is looked up. If the same request commits after the
        // lookup, this account is stale and saving it fails.
        Account account = findAccount(accountId);
        // Before the deposit rules: a repeated request succeeds even if the account was frozen meanwhile.
        Optional<Deposit> earlier = findEarlierDeposit(accountId, amount, idempotencyKey);
        if (earlier.isPresent()) {
            return new DepositResult(account, earlier.get());
        }

        account.deposit(amount);
        accountRepository.save(account);
        Deposit deposit = new Deposit(
                UUID.randomUUID(), accountId, amount, account.balance(), clock.instant(), idempotencyKey);
        depositRepository.save(deposit);
        // Last: the account row is then already locked by this transaction. Every use case writes accounts
        // before the ledger, so that two of them cannot wait for each other.
        ledgerRepository.save(LedgerTransaction.deposit(UUID.randomUUID(), deposit, caller.userId()));
        return new DepositResult(account, deposit);
    }

    private Account findAccount(UUID accountId) {
        return accountRepository.findById(accountId).orElseThrow(() -> new AccountNotFoundException(accountId));
    }

    private Optional<Deposit> findEarlierDeposit(UUID accountId, Money amount, UUID idempotencyKey) {
        Optional<Deposit> earlier = depositRepository.findByIdempotencyKey(accountId, idempotencyKey);
        if (earlier.isPresent() && !earlier.get().hasSameContent(accountId, amount)) {
            throw new IdempotencyKeyReusedException("deposit");
        }
        return earlier;
    }
}
