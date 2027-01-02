package de.kontower.kontower.account.infrastructure.persistence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.kontower.kontower.account.domain.Deposit;
import de.kontower.kontower.account.domain.Money;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.Currency;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** Pure unit tests: no Spring context, no database. */
class DepositJpaMapperTest {

    private static final Currency EUR = Currency.getInstance("EUR");

    private final DepositJpaMapper mapper = new DepositJpaMapper();

    private final Deposit deposit = new Deposit(UUID.randomUUID(), UUID.randomUUID(),
            Money.of(new BigDecimal("25.50"), EUR), Money.of(new BigDecimal("125.50"), EUR),
            Instant.parse("2027-01-02T10:15:30.123456Z"), UUID.randomUUID());

    @Test
    void toEntityMapsAllFields() {
        DepositJpaEntity entity = mapper.toEntity(deposit);

        assertThat(entity.getId()).isEqualTo(deposit.id());
        assertThat(entity.getAccountId()).isEqualTo(deposit.accountId());
        assertThat(entity.getAmount()).isEqualTo(new BigDecimal("25.50"));
        assertThat(entity.getCurrency()).isEqualTo("EUR");
        assertThat(entity.getBalanceAfter()).isEqualTo(new BigDecimal("125.50"));
        assertThat(entity.getExecutedAt()).isEqualTo(deposit.executedAt());
        assertThat(entity.getIdempotencyKey()).isEqualTo(deposit.idempotencyKey());
    }

    @Test
    void toDomainRestoresAnEqualDeposit() {
        assertThat(mapper.toDomain(mapper.toEntity(deposit))).isEqualTo(deposit);
    }

    @Test
    void toDomainRunsTheDomainValidation() {
        DepositJpaEntity impossible = new DepositJpaEntity(UUID.randomUUID(), UUID.randomUUID(),
                new BigDecimal("10.00"), "EUR", new BigDecimal("9.00"), Instant.now(), UUID.randomUUID());

        assertThatThrownBy(() -> mapper.toDomain(impossible))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("balanceAfter must not be less than amount");
    }

    @Test
    void rejectsNull() {
        assertThatThrownBy(() -> mapper.toEntity(null)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> mapper.toDomain(null)).isInstanceOf(NullPointerException.class);
    }
}
