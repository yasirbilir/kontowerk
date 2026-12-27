package de.kontower.kontower.account.infrastructure.persistence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.kontower.kontower.account.domain.Iban;
import de.kontower.kontower.account.domain.Money;
import de.kontower.kontower.account.domain.Transfer;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.Currency;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** Pure unit tests: no Spring context, no database. */
class TransferJpaMapperTest {

    private final TransferJpaMapper mapper = new TransferJpaMapper();

    private final Transfer transfer = new Transfer(UUID.randomUUID(),
            UUID.randomUUID(), Iban.of("DE66100200300010000001"),
            UUID.randomUUID(), Iban.of("DE39100200300010000002"),
            Money.of(new BigDecimal("25.50"), Currency.getInstance("EUR")),
            Instant.parse("2026-12-27T10:15:30.123456Z"), UUID.randomUUID());

    @Test
    void toEntityMapsAllFields() {
        TransferJpaEntity entity = mapper.toEntity(transfer);

        assertThat(entity.getId()).isEqualTo(transfer.id());
        assertThat(entity.getSourceAccountId()).isEqualTo(transfer.sourceAccountId());
        assertThat(entity.getSourceIban()).isEqualTo("DE66100200300010000001");
        assertThat(entity.getTargetAccountId()).isEqualTo(transfer.targetAccountId());
        assertThat(entity.getTargetIban()).isEqualTo("DE39100200300010000002");
        assertThat(entity.getAmount()).isEqualTo(new BigDecimal("25.50"));
        assertThat(entity.getCurrency()).isEqualTo("EUR");
        assertThat(entity.getExecutedAt()).isEqualTo(transfer.executedAt());
        assertThat(entity.getIdempotencyKey()).isEqualTo(transfer.idempotencyKey());
    }

    @Test
    void toDomainRestoresAnEqualTransfer() {
        assertThat(mapper.toDomain(mapper.toEntity(transfer))).isEqualTo(transfer);
    }

    @Test
    void toDomainRunsTheDomainValidation() {
        TransferJpaEntity zeroAmount = new TransferJpaEntity(UUID.randomUUID(),
                UUID.randomUUID(), "DE66100200300010000001", UUID.randomUUID(), "DE39100200300010000002",
                new BigDecimal("0.00"), "EUR", Instant.now(), UUID.randomUUID());

        assertThatThrownBy(() -> mapper.toDomain(zeroAmount))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("amount must be positive");
    }

    @Test
    void rejectsNull() {
        assertThatThrownBy(() -> mapper.toEntity(null)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> mapper.toDomain(null)).isInstanceOf(NullPointerException.class);
    }
}
