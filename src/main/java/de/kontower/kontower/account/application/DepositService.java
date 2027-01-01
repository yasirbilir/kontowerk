package de.kontower.kontower.account.application;

import de.kontower.kontower.account.domain.Account;
import de.kontower.kontower.account.domain.Money;
import de.kontower.kontower.shared.application.ConcurrencyConflictException;
import de.kontower.kontower.shared.application.TransactionRunner;
import java.util.Objects;
import java.util.UUID;

/**
 * Use case: deposit money into an existing account.
 * <p>
 * Reading the account, changing it and saving it run in one read-write transaction of the
 * {@link TransactionRunner}. With a database, a concurrent change to the same account is therefore
 * detected instead of being overwritten.
 */
public class DepositService {

    private final AccountRepository accountRepository;
    private final TransactionRunner transactionRunner;

    public DepositService(AccountRepository accountRepository, TransactionRunner transactionRunner) {
        this.accountRepository = Objects.requireNonNull(accountRepository, "accountRepository must not be null");
        this.transactionRunner = Objects.requireNonNull(transactionRunner, "transactionRunner must not be null");
    }

    /**
     * Adds {@code amount} to the balance and returns the updated account. The account itself
     * enforces the deposit rules, see {@link Account#deposit}; if it rejects the deposit, nothing
     * is saved.
     *
     * @throws NullPointerException         if an argument is null
     * @throws AccountNotFoundException     if no account with this id exists
     * @throws ConcurrencyConflictException if the account was changed concurrently
     */
    public Account deposit(UUID accountId, Money amount) {
        Objects.requireNonNull(accountId, "accountId must not be null");
        Objects.requireNonNull(amount, "amount must not be null");

        return transactionRunner.inTransaction(() -> {
            Account account = accountRepository.findById(accountId)
                    .orElseThrow(() -> new AccountNotFoundException(accountId));
            account.deposit(amount);
            accountRepository.save(account);
            return account;
        });
    }
}
