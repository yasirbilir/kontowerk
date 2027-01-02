package de.kontower.kontower.account.infrastructure.persistence;

import de.kontower.kontower.account.domain.Deposit;
import de.kontower.kontower.account.domain.Money;
import java.util.Currency;
import java.util.Objects;

/**
 * Converts between {@link Deposit} and {@link DepositJpaEntity}. As in {@link AccountJpaMapper},
 * stored data goes through the domain constructors again, so invalid rows are never accepted silently.
 */
final class DepositJpaMapper {

    DepositJpaEntity toEntity(Deposit deposit) {
        Objects.requireNonNull(deposit, "deposit must not be null");
        return new DepositJpaEntity(
                deposit.id(),
                deposit.accountId(),
                deposit.amount().amount(),
                deposit.amount().currency().getCurrencyCode(),
                deposit.balanceAfter().amount(),
                deposit.executedAt(),
                deposit.idempotencyKey());
    }

    Deposit toDomain(DepositJpaEntity entity) {
        Objects.requireNonNull(entity, "entity must not be null");
        Currency currency = Currency.getInstance(entity.getCurrency());
        return new Deposit(
                entity.getId(),
                entity.getAccountId(),
                Money.of(entity.getAmount(), currency),
                Money.of(entity.getBalanceAfter(), currency),
                entity.getExecutedAt(),
                entity.getIdempotencyKey());
    }
}
