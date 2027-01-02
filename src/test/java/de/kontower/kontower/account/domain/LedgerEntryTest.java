package de.kontower.kontower.account.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.util.Currency;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class LedgerEntryTest {

    private static Money eur(String amount) {
        return Money.of(new BigDecimal(amount), Currency.getInstance("EUR"));
    }

    @Test
    void factoriesSetTheDirection() {
        assertThat(LedgerEntry.debit(LedgerAccount.COUNTER_CASH, eur("25.50"))).isEqualTo(
                new LedgerEntry(LedgerAccount.COUNTER_CASH, EntryDirection.DEBIT, eur("25.50")));
        assertThat(LedgerEntry.credit(LedgerAccount.COUNTER_CASH, eur("25.50"))).isEqualTo(
                new LedgerEntry(LedgerAccount.COUNTER_CASH, EntryDirection.CREDIT, eur("25.50")));
    }

    /** The last value is positive, but less than half a cent. */
    @ParameterizedTest
    @ValueSource(strings = {"0", "0.00", "0.004"})
    void rejectsZeroAmount(String amount) {
        assertThatThrownBy(() -> LedgerEntry.debit(LedgerAccount.COUNTER_CASH, eur(amount)))
                .isInstanceOf(IllegalArgumentException.class).hasMessage("amount must be positive");
    }

    @Test
    void negativeAmountCannotBeCreated() {
        assertThatThrownBy(() -> LedgerEntry.credit(LedgerAccount.COUNTER_CASH, eur("-0.01")))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("must not be negative");
    }

    @Test
    void rejectsNullValues() {
        assertThatThrownBy(() -> new LedgerEntry(null, EntryDirection.DEBIT, eur("1.00")))
                .isInstanceOf(NullPointerException.class).hasMessage("account must not be null");
        assertThatThrownBy(() -> new LedgerEntry(LedgerAccount.COUNTER_CASH, null, eur("1.00")))
                .isInstanceOf(NullPointerException.class).hasMessage("direction must not be null");
        assertThatThrownBy(() -> new LedgerEntry(LedgerAccount.COUNTER_CASH, EntryDirection.DEBIT, null))
                .isInstanceOf(NullPointerException.class).hasMessage("amount must not be null");
    }
}
