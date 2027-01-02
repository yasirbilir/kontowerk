package de.kontower.kontower.account.infrastructure.persistence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.kontower.kontower.account.domain.EntryDirection;
import de.kontower.kontower.account.domain.LedgerAccount;
import de.kontower.kontower.account.domain.LedgerEntry;
import de.kontower.kontower.account.domain.LedgerTransaction;
import de.kontower.kontower.account.domain.LedgerTransactionType;
import de.kontower.kontower.account.domain.Money;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.Currency;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** Pure unit tests: no Spring context, no database. */
class LedgerJpaMapperTest {

    private static final UUID ACCOUNT_ID = UUID.randomUUID();

    private final LedgerJpaMapper mapper = new LedgerJpaMapper();

    private static Money eur(String amount) {
        return Money.of(new BigDecimal(amount), Currency.getInstance("EUR"));
    }

    private static LedgerTransaction transaction(LedgerTransactionType type, UUID transferId, UUID depositId, UUID user) {
        return new LedgerTransaction(UUID.randomUUID(), type, transferId, depositId, user,
                Instant.parse("2027-01-02T10:15:30.123456Z"), List.of(
                        LedgerEntry.debit(LedgerAccount.COUNTER_CASH, eur("25.50")),
                        LedgerEntry.credit(LedgerAccount.customerDeposits(ACCOUNT_ID), eur("25.50"))));
    }

    @Test
    void toEntityMapsAllFields() {
        LedgerTransaction deposit =
                transaction(LedgerTransactionType.DEPOSIT, null, UUID.randomUUID(), UUID.randomUUID());

        LedgerTransactionJpaEntity entity = mapper.toEntity(deposit);

        assertThat(entity.getId()).isEqualTo(deposit.id());
        assertThat(entity.getType()).isEqualTo(LedgerTransactionType.DEPOSIT);
        assertThat(entity.getTransferId()).isNull();
        assertThat(entity.getDepositId()).isEqualTo(deposit.depositId());
        assertThat(entity.getInitiatedBy()).isEqualTo(deposit.initiatedBy());
        assertThat(entity.getPostedAt()).isEqualTo(deposit.postedAt());
        assertThat(entity.getEntryCount()).isEqualTo(2);
        LedgerEntryJpaEmbeddable cash = entity.getEntries().getFirst();
        assertThat(cash.getLedgerAccount()).isEqualTo(LedgerAccount.Type.COUNTER_CASH);
        assertThat(cash.getAccountId()).isNull();
        assertThat(cash.getDirection()).isEqualTo(EntryDirection.DEBIT);
        assertThat(cash.getAmount()).isEqualTo(new BigDecimal("25.50"));
        assertThat(cash.getCurrency()).isEqualTo("EUR");
        LedgerEntryJpaEmbeddable customer = entity.getEntries().getLast();
        assertThat(customer.getLedgerAccount()).isEqualTo(LedgerAccount.Type.CUSTOMER_DEPOSITS);
        assertThat(customer.getAccountId()).isEqualTo(ACCOUNT_ID);
        assertThat(customer.getDirection()).isEqualTo(EntryDirection.CREDIT);
    }

    @Test
    void toDomainRestoresAnEqualTransactionOfEveryType() {
        for (LedgerTransaction transaction : List.of(
                transaction(LedgerTransactionType.TRANSFER, UUID.randomUUID(), null, UUID.randomUUID()),
                transaction(LedgerTransactionType.DEPOSIT, null, UUID.randomUUID(), UUID.randomUUID()),
                transaction(LedgerTransactionType.OPENING_BALANCE, null, null, null))) {
            assertThat(mapper.toDomain(mapper.toEntity(transaction))).isEqualTo(transaction);
        }
    }

    @Test
    void toDomainRunsTheDomainValidation() {
        LedgerTransactionJpaEntity oneEntry = new LedgerTransactionJpaEntity(UUID.randomUUID(),
                LedgerTransactionType.OPENING_BALANCE, null, null, null, Instant.now(),
                List.of(new LedgerEntryJpaEmbeddable(LedgerAccount.Type.OPENING_BALANCE, null, EntryDirection.DEBIT,
                        BigDecimal.TEN, "EUR")));

        assertThatThrownBy(() -> mapper.toDomain(oneEntry))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("a ledger transaction must have at least two entries");
    }

    @Test
    void rejectsNull() {
        assertThatThrownBy(() -> mapper.toEntity(null)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> mapper.toDomain(null)).isInstanceOf(NullPointerException.class);
    }
}
