package de.kontower.kontower.account.application;

import de.kontower.kontower.account.domain.Account;
import de.kontower.kontower.account.domain.Iban;
import de.kontower.kontower.account.domain.LedgerTransaction;
import de.kontower.kontower.account.domain.Money;
import de.kontower.kontower.account.domain.TargetAccountUnavailableException;
import de.kontower.kontower.account.domain.Transfer;
import de.kontower.kontower.shared.application.Caller;
import de.kontower.kontower.shared.application.ConcurrencyConflictException;
import de.kontower.kontower.shared.application.TransactionRunner;
import java.time.Clock;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * Use case: transfer money from one KontoWerk account to another one, found by its IBAN.
 * <p>
 * Both balances, the {@link Transfer} and its {@link LedgerTransaction} are stored in one read-write
 * transaction of the {@link TransactionRunner}: either all four or nothing.
 * <p>
 * <b>Repeated requests.</b> The client sends an idempotency key. If the source account already
 * made a transfer with that key, this transfer is returned, no money moves and nothing
 * is posted to the ledger.
 * <p>
 * <b>Two different concurrency problems:</b>
 * <ul>
 *   <li><i>Lost update:</i> a transfer calculates with a balance that another transaction has
 *       changed meanwhile. Optimistic locking detects this when the account is saved.</li>
 *   <li><i>Deadlock:</i> A to B and B to A each hold one account row and wait for the other.
 *       Optimistic locking does not prevent this; a fixed order does. The account with the lower
 *       id is always saved first, so the second transfer waits before it holds a row itself.
 *       Every other use case that saves several accounts must use the same order. The ledger is
 *       written last, when both account rows are already locked.</li>
 * </ul>
 * Both end as {@link ConcurrencyConflictException} with nothing stored.
 */
public class TransferService {

    private final AccountRepository accountRepository;
    private final TransferRepository transferRepository;
    private final LedgerRepository ledgerRepository;
    private final TransactionRunner transactionRunner;
    private final Clock clock;

    public TransferService(AccountRepository accountRepository, TransferRepository transferRepository,
            LedgerRepository ledgerRepository, TransactionRunner transactionRunner, Clock clock) {
        this.accountRepository = Objects.requireNonNull(accountRepository, "accountRepository must not be null");
        this.transferRepository = Objects.requireNonNull(transferRepository, "transferRepository must not be null");
        this.ledgerRepository = Objects.requireNonNull(ledgerRepository, "ledgerRepository must not be null");
        this.transactionRunner = Objects.requireNonNull(transactionRunner, "transactionRunner must not be null");
        this.clock = Objects.requireNonNull(clock, "clock must not be null");
    }

    /**
     * Transfers {@code amount} and returns the stored transfer, or the earlier transfer if this is
     * a repeated request. The transfer rules are enforced by {@link Account#transferTo}.
     * <p>
     * Only the owner of the source account can transfer from it, not even an employee: a transfer is
     * an order of the customer.
     *
     * @throws NullPointerException              if an argument is null
     * @throws AccountNotFoundException          if the source account does not exist or does not belong to
     *                                           the caller; the two cannot be told apart
     * @throws TargetAccountUnavailableException if no account has {@code targetIban}, or that
     *                                           account cannot receive the transfer
     * @throws IdempotencyKeyReusedException     if the key was already used for another transfer
     * @throws ConcurrencyConflictException      if an account was changed concurrently; the same
     *                                           request can be sent again with the same key
     */
    public Transfer transfer(Caller caller, UUID sourceAccountId, Iban targetIban, Money amount,
            UUID idempotencyKey) {
        Objects.requireNonNull(caller, "caller must not be null");
        Objects.requireNonNull(sourceAccountId, "sourceAccountId must not be null");
        Objects.requireNonNull(targetIban, "targetIban must not be null");
        Objects.requireNonNull(amount, "amount must not be null");
        Objects.requireNonNull(idempotencyKey, "idempotencyKey must not be null");

        try {
            return transactionRunner.inTransaction(
                    () -> findOrMakeTransfer(caller, sourceAccountId, targetIban, amount, idempotencyKey));
        } catch (ConcurrencyConflictException conflict) {
            // The same request may have won. Its transfer is only visible in a new transaction.
            // The caller is the owner: a conflict appears when an account is saved, after that check.
            return transactionRunner.inReadOnlyTransaction(
                            () -> findEarlierTransfer(sourceAccountId, targetIban, amount, idempotencyKey))
                    .orElseThrow(() -> conflict);
        }
    }

    private Transfer findOrMakeTransfer(Caller caller, UUID sourceAccountId, Iban targetIban, Money amount,
            UUID idempotencyKey) {
        // The account must be read before the key is looked up. If the same request commits after the
        // lookup, this account is stale and saving it fails. The other way round, the new balance
        // could be read and reported as insufficient although the transfer was made.
        // The owner is checked before the key, which would otherwise reveal transfers of somebody else.
        Account source = accountRepository.findById(sourceAccountId)
                .filter(account -> caller.isCustomer(account.customerId()))
                .orElseThrow(() -> new AccountNotFoundException(sourceAccountId));
        Optional<Transfer> earlier = findEarlierTransfer(sourceAccountId, targetIban, amount, idempotencyKey);
        if (earlier.isPresent()) {
            return earlier.get();
        }

        // Before the target is looked up, so that the answer does not reveal whether it exists.
        source.requireCanTransfer(amount);
        Account target = accountRepository.findByIban(targetIban).orElseThrow(TargetAccountUnavailableException::new);
        source.transferTo(target, amount);

        saveLowerIdFirst(source, target);
        Transfer transfer = new Transfer(UUID.randomUUID(), source.id(), source.iban(), target.id(), target.iban(),
                amount, clock.instant(), idempotencyKey);
        transferRepository.save(transfer);
        ledgerRepository.save(LedgerTransaction.transfer(UUID.randomUUID(), transfer, caller.userId()));
        return transfer;
    }

    private Optional<Transfer> findEarlierTransfer(UUID sourceAccountId, Iban targetIban, Money amount,
            UUID idempotencyKey) {
        Optional<Transfer> earlier = transferRepository.findByIdempotencyKey(sourceAccountId, idempotencyKey);
        if (earlier.isPresent() && !earlier.get().hasSameContent(sourceAccountId, targetIban, amount)) {
            throw new IdempotencyKeyReusedException("transfer");
        }
        return earlier;
    }

    /** The fixed order that prevents deadlocks, see the class comment. */
    private void saveLowerIdFirst(Account source, Account target) {
        boolean sourceFirst = source.id().compareTo(target.id()) < 0;
        accountRepository.save(sourceFirst ? source : target);
        accountRepository.save(sourceFirst ? target : source);
    }
}
