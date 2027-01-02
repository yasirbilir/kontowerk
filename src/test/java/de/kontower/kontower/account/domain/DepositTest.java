package de.kontower.kontower.account.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Currency;
import java.util.UUID;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.Test;

class DepositTest {

    private static final UUID ID = UUID.randomUUID();
    private static final UUID ACCOUNT_ID = UUID.randomUUID();
    private static final UUID KEY = UUID.randomUUID();
    private static final Instant NOW = Instant.parse("2027-01-02T10:15:30.123456Z");

    private static Money money(String amount, String currency) {
        return Money.of(new BigDecimal(amount), Currency.getInstance(currency));
    }

    private static Money eur(String amount) {
        return money(amount, "EUR");
    }

    private static Deposit deposit(Money amount, Money balanceAfter) {
        return new Deposit(ID, ACCOUNT_ID, amount, balanceAfter, NOW, KEY);
    }

    @Test
    void keepsAllValues() {
        Deposit deposit = deposit(eur("25.50"), eur("125.50"));

        assertThat(deposit.id()).isEqualTo(ID);
        assertThat(deposit.accountId()).isEqualTo(ACCOUNT_ID);
        assertThat(deposit.amount()).isEqualTo(eur("25.50"));
        assertThat(deposit.balanceAfter()).isEqualTo(eur("125.50"));
        assertThat(deposit.executedAt()).isEqualTo(NOW);
        assertThat(deposit.idempotencyKey()).isEqualTo(KEY);
    }

    /** PostgreSQL stores microseconds; without this, a stored deposit would differ from the original. */
    @Test
    void cutsTheTimeToMicroseconds() {
        assertThat(new Deposit(ID, ACCOUNT_ID, eur("1.00"), eur("1.00"), NOW.plusNanos(789), KEY).executedAt())
                .isEqualTo(NOW);
    }

    @Test
    void firstDepositIntoAnEmptyAccountIsTheWholeBalance() {
        assertThat(deposit(eur("10.00"), eur("10.00")).balanceAfter()).isEqualTo(eur("10.00"));
    }

    @Test
    void rejectsImpossibleAmounts() {
        assertThatThrownBy(() -> deposit(eur("0.00"), eur("10.00")))
                .isInstanceOf(IllegalArgumentException.class).hasMessage("amount must be positive");
        assertThatThrownBy(() -> deposit(eur("10.00"), eur("9.99")))
                .isInstanceOf(IllegalArgumentException.class).hasMessage("balanceAfter must not be less than amount");
        assertThatThrownBy(() -> deposit(eur("10.00"), money("10.00", "USD")))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("same currency");
    }

    @Test
    void sameContentMeansAccountAmountAndCurrency() {
        Deposit deposit = deposit(eur("25.50"), eur("125.50"));

        assertThat(deposit.hasSameContent(ACCOUNT_ID, eur("25.5"))).isTrue();
        assertThat(deposit.hasSameContent(ACCOUNT_ID, eur("25.51"))).isFalse();
        assertThat(deposit.hasSameContent(ACCOUNT_ID, money("25.50", "USD"))).isFalse();
        assertThat(deposit.hasSameContent(UUID.randomUUID(), eur("25.50"))).isFalse();
    }

    @Test
    void rejectsNullValues() {
        Money one = eur("1.00");
        assertNullRejected("id", () -> new Deposit(null, ACCOUNT_ID, one, one, NOW, KEY));
        assertNullRejected("accountId", () -> new Deposit(ID, null, one, one, NOW, KEY));
        assertNullRejected("amount", () -> new Deposit(ID, ACCOUNT_ID, null, one, NOW, KEY));
        assertNullRejected("balanceAfter", () -> new Deposit(ID, ACCOUNT_ID, one, null, NOW, KEY));
        assertNullRejected("executedAt", () -> new Deposit(ID, ACCOUNT_ID, one, one, null, KEY));
        assertNullRejected("idempotencyKey", () -> new Deposit(ID, ACCOUNT_ID, one, one, NOW, null));
    }

    private static void assertNullRejected(String name, ThrowingCallable creation) {
        assertThatThrownBy(creation).isInstanceOf(NullPointerException.class).hasMessage(name + " must not be null");
    }
}
