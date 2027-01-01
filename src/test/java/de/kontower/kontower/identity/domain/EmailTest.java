package de.kontower.kontower.identity.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.Locale;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class EmailTest {

    @Test
    void isTrimmedAndLowerCase() {
        assertThat(new Email(" \tAda.Lovelace@Example.DE\n").value()).isEqualTo("ada.lovelace@example.de");
        assertThat(new Email("ADA@EXAMPLE.DE")).isEqualTo(new Email("ada@example.de"));
    }

    /** In Turkish, the lower case of I is ı, which would give a second address for the same user. */
    @Test
    void lowerCaseDoesNotDependOnTheLanguageOfTheServer() {
        Locale before = Locale.getDefault();
        try {
            Locale.setDefault(Locale.forLanguageTag("tr"));
            assertThat(new Email("INFO@EXAMPLE.DE").value()).isEqualTo("info@example.de");
        } finally {
            Locale.setDefault(before);
        }
    }

    @Test
    void dotsAndPlusPartsMakeDifferentAddresses() {
        assertThat(new Email("a.b@example.de")).isNotEqualTo(new Email("ab@example.de"));
        assertThat(new Email("a+x@example.de")).isNotEqualTo(new Email("a@example.de"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"a@b.de", "o'neil_1-x+tag@mail.sub-domain.example.com", "joerg@xn--mller-kva.de"})
    void acceptsValidAddresses(String value) {
        assertThat(new Email(value).value()).isEqualTo(value);
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "  ", "ada", "@example.de", "ada@", "ada@example", "a@b@example.de", "a da@example.de",
            ".ada@example.de", "ada.@example.de", "a..b@example.de", "ada@-example.de", "ada@example-.de",
            "ada@example..de", "ada@example.de.", "ada@example.de\u0000", "Ada <ada@example.de>",
            // not ASCII; the last one starts with the Kelvin sign, whose lower case is an ordinary k
            "jörg@example.de", "ada@müller.de", "аda@example.de", "\u212Aarl@example.de"})
    void rejectsInvalidAndNonAsciiAddresses(String value) {
        assertThatThrownBy(() -> new Email(value))
                .isInstanceOf(InvalidRegistrationDataException.class)
                .hasMessage("email is not a valid address");
    }

    @Test
    void lengthIsLimited() {
        String domain = "@" + "d".repeat(63) + "." + "d".repeat(63) + "." + "d".repeat(58) + ".de";
        String longest = "a".repeat(64) + domain;
        assertThat(longest).hasSize(Email.MAX_LENGTH);
        assertThat(new Email(longest).value()).isEqualTo(longest);

        assertThatThrownBy(() -> new Email("a".repeat(64) + "@d" + domain.substring(1)))
                .isInstanceOf(InvalidRegistrationDataException.class);
        assertThatThrownBy(() -> new Email("a".repeat(65) + "@example.de"))
                .isInstanceOf(InvalidRegistrationDataException.class);
    }

    @Test
    void nullIsRejectedAndToStringHidesTheAddress() {
        assertThatNullPointerException().isThrownBy(() -> new Email(null));
        assertThat(new Email("ada@example.de")).hasToString("Email[hidden]");
    }
}
