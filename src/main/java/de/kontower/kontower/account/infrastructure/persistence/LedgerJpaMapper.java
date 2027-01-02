package de.kontower.kontower.account.infrastructure.persistence;

import de.kontower.kontower.account.domain.LedgerAccount;
import de.kontower.kontower.account.domain.LedgerEntry;
import de.kontower.kontower.account.domain.LedgerTransaction;
import de.kontower.kontower.account.domain.Money;
import java.util.Currency;
import java.util.Objects;

/**
 * Converts between {@link LedgerTransaction} and {@link LedgerTransactionJpaEntity}, including the
 * entries. As in {@link AccountJpaMapper}, stored data goes through the domain constructors again, so
 * invalid rows are never accepted silently.
 */
final class LedgerJpaMapper {

    LedgerTransactionJpaEntity toEntity(LedgerTransaction transaction) {
        Objects.requireNonNull(transaction, "transaction must not be null");
        return new LedgerTransactionJpaEntity(
                transaction.id(),
                transaction.type(),
                transaction.transferId(),
                transaction.depositId(),
                transaction.initiatedBy(),
                transaction.postedAt(),
                transaction.entries().stream().map(LedgerJpaMapper::toEmbeddable).toList());
    }

    LedgerTransaction toDomain(LedgerTransactionJpaEntity entity) {
        Objects.requireNonNull(entity, "entity must not be null");
        return new LedgerTransaction(
                entity.getId(),
                entity.getType(),
                entity.getTransferId(),
                entity.getDepositId(),
                entity.getInitiatedBy(),
                entity.getPostedAt(),
                entity.getEntries().stream().map(LedgerJpaMapper::toDomain).toList());
    }

    private static LedgerEntryJpaEmbeddable toEmbeddable(LedgerEntry entry) {
        return new LedgerEntryJpaEmbeddable(
                entry.account().type(),
                entry.account().accountId(),
                entry.direction(),
                entry.amount().amount(),
                entry.amount().currency().getCurrencyCode());
    }

    private static LedgerEntry toDomain(LedgerEntryJpaEmbeddable entry) {
        return new LedgerEntry(
                new LedgerAccount(entry.getLedgerAccount(), entry.getAccountId()),
                entry.getDirection(),
                Money.of(entry.getAmount(), Currency.getInstance(entry.getCurrency())));
    }
}
