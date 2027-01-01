package de.kontower.kontower.identity.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** {@link RawPassword} and {@link PasswordHash}. */
class PasswordTest {

    @Test
    void passwordNeedsTwelveCharacters() {
        assertThat(new RawPassword("x".repeat(12)).value()).hasSize(12);
        assertRejected("x".repeat(11), "password must have at least 12 characters");
        // An emoji is one character for the user, although Java counts two.
        assertRejected("😀".repeat(11), "password must have at least 12 characters");
        assertThat(new RawPassword("😀".repeat(12)).value()).isEqualTo("😀".repeat(12));
    }

    @Test
    void passwordHasAtMost72BytesInUtf8() {
        assertThat(new RawPassword("x".repeat(72)).value()).hasSize(72);
        assertThat(new RawPassword("ü".repeat(36)).value()).hasSize(36);
        assertRejected("x".repeat(73), "password must not be longer than 72 bytes in UTF-8");
        assertRejected("ü".repeat(37), "password must not be longer than 72 bytes in UTF-8");
    }

    @Test
    void passwordIsNotChanged() {
        assertThat(new RawPassword("  Spaces Count  ").value()).isEqualTo("  Spaces Count  ");
    }

    @ParameterizedTest
    @ValueSource(strings = {"twelve-chars\u0000", "twelve-chars\n", "twelve-chars\uD800"})
    void passwordWithControlCharactersOrHalfSurrogatesIsRejected(String value) {
        assertRejected(value, "password contains invalid characters");
    }

    private static void assertRejected(String password, String message) {
        assertThatThrownBy(() -> new RawPassword(password))
                .isInstanceOf(InvalidRegistrationDataException.class)
                .hasMessage(message);
    }

    @Test
    void hashNeedsAnAlgorithmPrefix() {
        assertThat(new PasswordHash("{bcrypt}$2a$10$abc").value()).isEqualTo("{bcrypt}$2a$10$abc");
        for (String invalid : new String[] {"", "my plain password", "$2a$10$abc", "{}abc", "{bcrypt}",
                "{bcrypt}" + "x".repeat(248)}) {
            assertThatIllegalArgumentException().isThrownBy(() -> new PasswordHash(invalid))
                    .withMessage("not a password hash with an algorithm prefix");
        }
    }

    @Test
    void nullIsRejectedAndToStringHidesTheValue() {
        assertThatNullPointerException().isThrownBy(() -> new RawPassword(null));
        assertThatNullPointerException().isThrownBy(() -> new PasswordHash(null));
        assertThat(new RawPassword("correct horse battery")).hasToString("RawPassword[hidden]");
        assertThat(new PasswordHash("{bcrypt}abc")).hasToString("PasswordHash[hidden]");
    }
}
