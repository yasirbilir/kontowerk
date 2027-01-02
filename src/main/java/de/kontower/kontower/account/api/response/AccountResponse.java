package de.kontower.kontower.account.api.response;

import de.kontower.kontower.account.application.DepositResult;
import de.kontower.kontower.account.domain.Account;
import de.kontower.kontower.account.domain.AccountStatus;
import de.kontower.kontower.account.domain.Money;
import java.math.BigDecimal;
import java.util.UUID;

/**
 * HTTP representation of an account. Decouples the JSON contract from the domain model.
 */
public record AccountResponse(
        UUID accountId,
        UUID customerId,
        String iban,
        BigDecimal balance,
        String currency,
        String status) {

    public static AccountResponse from(Account account) {
        return new AccountResponse(
                account.id(),
                account.customerId(),
                account.iban().value(),
                account.balance().amount(),
                account.balance().currency().getCurrencyCode(),
                account.status().name());
    }

    /**
     * The account as it was right after the deposit, also for a repeated request. The balance comes from
     * the deposit. The status was {@code ACTIVE}, because no other account accepts deposits.
     */
    public static AccountResponse from(DepositResult result) {
        Account account = result.account();
        Money balance = result.deposit().balanceAfter();
        return new AccountResponse(
                account.id(),
                account.customerId(),
                account.iban().value(),
                balance.amount(),
                balance.currency().getCurrencyCode(),
                AccountStatus.ACTIVE.name());
    }
}
