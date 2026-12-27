package de.kontower.kontower.account.infrastructure.persistence;

import de.kontower.kontower.account.domain.Iban;
import de.kontower.kontower.account.domain.Money;
import de.kontower.kontower.account.domain.Transfer;
import java.util.Currency;
import java.util.Objects;

/**
 * Converts between {@link Transfer} and {@link TransferJpaEntity}. As in {@link AccountJpaMapper},
 * stored data goes through the domain constructors again, so invalid rows are never accepted silently.
 */
final class TransferJpaMapper {

    TransferJpaEntity toEntity(Transfer transfer) {
        Objects.requireNonNull(transfer, "transfer must not be null");
        return new TransferJpaEntity(
                transfer.id(),
                transfer.sourceAccountId(),
                transfer.sourceIban().value(),
                transfer.targetAccountId(),
                transfer.targetIban().value(),
                transfer.amount().amount(),
                transfer.amount().currency().getCurrencyCode(),
                transfer.executedAt(),
                transfer.idempotencyKey());
    }

    Transfer toDomain(TransferJpaEntity entity) {
        Objects.requireNonNull(entity, "entity must not be null");
        return new Transfer(
                entity.getId(),
                entity.getSourceAccountId(),
                Iban.of(entity.getSourceIban()),
                entity.getTargetAccountId(),
                Iban.of(entity.getTargetIban()),
                Money.of(entity.getAmount(), Currency.getInstance(entity.getCurrency())),
                entity.getExecutedAt(),
                entity.getIdempotencyKey());
    }
}
