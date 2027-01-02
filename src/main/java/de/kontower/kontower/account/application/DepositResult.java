package de.kontower.kontower.account.application;

import de.kontower.kontower.account.domain.Account;
import de.kontower.kontower.account.domain.Deposit;
import java.util.Objects;

/**
 * Result of {@link DepositService#deposit}, the same for the first request and every repeated one.
 *
 * @param account the account that received the deposit. After a repeated request its balance and status
 *                are the current ones and may differ from those right after the deposit.
 * @param deposit the deposit with the balance right after it
 */
public record DepositResult(Account account, Deposit deposit) {

    public DepositResult {
        Objects.requireNonNull(account, "account must not be null");
        Objects.requireNonNull(deposit, "deposit must not be null");
    }
}
