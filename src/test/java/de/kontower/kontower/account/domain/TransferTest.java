package de.kontower.kontower.account.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Currency;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class TransferTest {

    private static final UUID ID = UUID.randomUUID();
    private static final UUID SOURCE_ID = UUID.randomUUID();
    private static final UUID TARGET_ID = UUID.randomUUID();
    private static final UUID KEY = UUID.randomUUID();
    /** Fictional KontoWerk IBANs. */
    private static final Iban SOURCE_IBAN = Iban.of("DE66100200300010000001");
    private static final Iban TARGET_IBAN = Iban.of("DE39100200300010000002");
    private static final Iban OTHER_IBAN = Iban.of("DE89370400440532013000");
    private static final Instant NOW = Instant.parse("2026-12-27T10:15:30.123456Z");

    @Test
    void keepsAllValues() {
        Transfer transfer = transfer(eur("25.50"), NOW);

        assertThat(transfer.id()).isEqualTo(ID);
        assertThat(transfer.sourceAccountId()).isEqualTo(SOURCE_ID);
        assertThat(transfer.sourceIban()).isEqualTo(SOURCE_IBAN);
        assertThat(transfer.targetAccountId()).isEqualTo(TARGET_ID);
        assertThat(transfer.targetIban()).isEqualTo(TARGET_IBAN);
        assertThat(transfer.amount()).isEqualTo(eur("25.50"));
        assertThat(transfer.executedAt()).isEqualTo(NOW);
        assertThat(transfer.idempotencyKey()).isEqualTo(KEY);
    }

    /** PostgreSQL stores microseconds; without this, a stored transfer would differ from the original. */
    @Test
    void cutsTheTimeToMicroseconds() {
        assertThat(transfer(eur("1.00"), NOW.plusNanos(789)).executedAt()).isEqualTo(NOW);
    }

    @Test
    void rejectsZeroAmount() {
        assertThatThrownBy(() -> transfer(eur("0.00"), NOW))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("amount must be positive");
    }

    @Test
    void rejectsTheSameSourceAndTarget() {
        assertThatThrownBy(() -> new Transfer(
                ID, SOURCE_ID, SOURCE_IBAN, SOURCE_ID, TARGET_IBAN, eur("1.00"), NOW, KEY))
                .isInstanceOf(SameAccountTransferException.class);
        assertThatThrownBy(() -> new Transfer(
                ID, SOURCE_ID, SOURCE_IBAN, TARGET_ID, SOURCE_IBAN, eur("1.00"), NOW, KEY))
                .isInstanceOf(SameAccountTransferException.class);
    }

    @Test
    void rejectsNullValues() {
        Money amount = eur("1.00");
        assertNullRejected("id", () -> new Transfer(
                null, SOURCE_ID, SOURCE_IBAN, TARGET_ID, TARGET_IBAN, amount, NOW, KEY));
        assertNullRejected("sourceAccountId", () -> new Transfer(
                ID, null, SOURCE_IBAN, TARGET_ID, TARGET_IBAN, amount, NOW, KEY));
        assertNullRejected("sourceIban", () -> new Transfer(
                ID, SOURCE_ID, null, TARGET_ID, TARGET_IBAN, amount, NOW, KEY));
        assertNullRejected("targetAccountId", () -> new Transfer(
                ID, SOURCE_ID, SOURCE_IBAN, null, TARGET_IBAN, amount, NOW, KEY));
        assertNullRejected("targetIban", () -> new Transfer(
                ID, SOURCE_ID, SOURCE_IBAN, TARGET_ID, null, amount, NOW, KEY));
        assertNullRejected("amount", () -> new Transfer(
                ID, SOURCE_ID, SOURCE_IBAN, TARGET_ID, TARGET_IBAN, null, NOW, KEY));
        assertNullRejected("executedAt", () -> new Transfer(
                ID, SOURCE_ID, SOURCE_IBAN, TARGET_ID, TARGET_IBAN, amount, null, KEY));
        assertNullRejected("idempotencyKey", () -> new Transfer(
                ID, SOURCE_ID, SOURCE_IBAN, TARGET_ID, TARGET_IBAN, amount, NOW, null));
    }

    // --- hasSameContent (repeated requests) ---

    @Test
    void recognizesTheSameContentRegardlessOfTrailingZeros() {
        assertThat(transfer(eur("25.50"), NOW).hasSameContent(SOURCE_ID, TARGET_IBAN, eur("25.5"))).isTrue();
    }

    @Test
    void recognizesDifferentContent() {
        Transfer transfer = transfer(eur("25.50"), NOW);
        Money dollars = Money.of(new BigDecimal("25.50"), Currency.getInstance("USD"));

        assertThat(transfer.hasSameContent(UUID.randomUUID(), TARGET_IBAN, eur("25.50"))).isFalse();
        assertThat(transfer.hasSameContent(SOURCE_ID, OTHER_IBAN, eur("25.50"))).isFalse();
        assertThat(transfer.hasSameContent(SOURCE_ID, TARGET_IBAN, eur("25.51"))).isFalse();
        assertThat(transfer.hasSameContent(SOURCE_ID, TARGET_IBAN, dollars)).isFalse();
    }

    private static void assertNullRejected(String name, Runnable creation) {
        assertThatThrownBy(creation::run)
                .isInstanceOf(NullPointerException.class)
                .hasMessage(name + " must not be null");
    }

    private static Transfer transfer(Money amount, Instant executedAt) {
        return new Transfer(ID, SOURCE_ID, SOURCE_IBAN, TARGET_ID, TARGET_IBAN, amount, executedAt, KEY);
    }

    private static Money eur(String amount) {
        return Money.of(new BigDecimal(amount), Currency.getInstance("EUR"));
    }
}
