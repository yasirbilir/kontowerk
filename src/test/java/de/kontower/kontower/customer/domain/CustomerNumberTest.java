package de.kontower.kontower.customer.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class CustomerNumberTest {

    @ParameterizedTest
    @ValueSource(strings = {"1000000000", "9999999999", "0000000001"})
    void acceptsExactlyTenDigits(String value) {
        assertThat(CustomerNumber.of(value).value()).isEqualTo(value);
    }

    /** The last value has ten digits, but not ASCII digits. */
    @ParameterizedTest
    @ValueSource(strings = {"", "123456789", "12345678901", "12345678a0", "-123456789", " 123456789",
            "123456789\n", "\u0661\u0662\u0663\u0664\u0665\u0666\u0667\u0668\u0669\u0660"})
    void rejectsEverythingElse(String value) {
        assertThatThrownBy(() -> CustomerNumber.of(value))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("customer number must have exactly 10 digits");
    }

    @Test
    void rejectsNull() {
        assertThatThrownBy(() -> CustomerNumber.of(null)).isInstanceOf(NullPointerException.class);
    }

    @Test
    void equalityIsBasedOnTheValue() {
        assertThat(CustomerNumber.of("1000000000")).isEqualTo(CustomerNumber.of("1000000000"))
                .isNotEqualTo(CustomerNumber.of("1000000001"));
    }
}
