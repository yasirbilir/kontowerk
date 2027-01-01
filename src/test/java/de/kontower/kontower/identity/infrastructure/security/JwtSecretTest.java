package de.kontower.kontower.identity.infrastructure.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.Base64;
import java.util.HexFormat;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class JwtSecretTest {

    private static final SecureRandom RANDOM = new SecureRandom();
    private static final String WRONG_LENGTH = "the JWT secret must have exactly 32 bytes";
    private static final String NOT_CANONICAL = "the JWT secret is not canonical Base64";
    private static final String NOT_RANDOM = "the JWT secret is not random";

    private static byte[] randomBytes(int length) {
        byte[] bytes = new byte[length];
        RANDOM.nextBytes(bytes);
        return bytes;
    }

    private static String base64(byte[] bytes) {
        return Base64.getEncoder().encodeToString(bytes);
    }

    private static void assertRejected(String secret, String message) {
        assertThatThrownBy(() -> JwtSecret.parse(secret))
                .isInstanceOf(IllegalArgumentException.class)
                .hasNoCause()
                .hasMessage(message + "; create one with: openssl rand -base64 32");
    }

    /** The checks must never refuse a good secret. */
    @Test
    void randomSecretsAreAccepted() {
        for (int i = 0; i < 20_000; i++) {
            String secret = base64(randomBytes(32));
            assertThatCode(() -> JwtSecret.parse(secret)).doesNotThrowAnyException();
        }
    }

    @Test
    void surroundingWhitespaceIsIgnored() {
        byte[] bytes = randomBytes(32);
        assertThat(JwtSecret.parse(" " + base64(bytes) + "\n").getEncoded()).isEqualTo(bytes);
    }

    @Test
    void generatedSecretsAreDifferentAndPassTheChecks() {
        byte[] first = JwtSecret.random().getEncoded();

        assertThat(first).hasSize(32).isNotEqualTo(JwtSecret.random().getEncoded());
        assertThat(JwtSecret.parse(base64(first)).getEncoded()).isEqualTo(first);
    }

    @Test
    void secretWithAnotherLengthOrMalformedSecretIsRejected() {
        assertRejected("", WRONG_LENGTH);
        for (int length : new int[] {16, 31, 33, 48, 64}) {
            assertRejected(base64(randomBytes(length)), WRONG_LENGTH);
        }
        // As random, but another format: its characters happen to be valid Base64.
        assertRejected(HexFormat.of().formatHex(randomBytes(32)), WRONG_LENGTH);
        assertRejected("my-very-secret-signing-key_for-kontowerk!", "the JWT secret is not valid Base64");
    }

    /** Every secret has only one accepted spelling. */
    @Test
    void nonCanonicalEncodingIsRejected() {
        String canonical = base64(HexFormat.of().parseHex(
                "9f1c7be204d85a3361ef90b72c4d18a6f35e0b7ac98214dd6b37e5f0428c1900"));
        assertThat(canonical).endsWith("A=");
        assertThatCode(() -> JwtSecret.parse(canonical)).doesNotThrowAnyException();

        // Java decodes both to the same bytes.
        assertRejected(canonical.replace("=", ""), NOT_CANONICAL);
        assertRejected(canonical.replace("A=", "B="), NOT_CANONICAL);
    }

    /** Letters and digits are valid Base64, and the decoded bytes look random. */
    @ParameterizedTest
    @ValueSource(strings = {
            "thisIsMyVerySecretKeyForTheKontoWerkBankApp1",
            "correctHorseBatteryStapleAndSomeMoreWordsHer",
            "MySuperSecretJwtSigningKeyForProduction2027x",
            "kontowerkkontowerkkontowerkkontowerkkontower"})
    void typedTextOfTheSameLengthIsRejected(String text) {
        assertThat(text).hasSize(44);

        assertRejected(text, WRONG_LENGTH);
        assertRejected(text.substring(0, 43), NOT_CANONICAL);
    }

    @Test
    void predictableSecretInTheRightFormatIsRejected() {
        byte[] sequence = new byte[32];
        for (int i = 0; i < sequence.length; i++) {
            sequence[i] = (byte) (i * 7);
        }
        byte[] repeated = new byte[32];
        byte[] block = randomBytes(16);
        System.arraycopy(block, 0, repeated, 0, 16);
        System.arraycopy(block, 0, repeated, 16, 16);

        assertRejected(base64(new byte[32]), NOT_RANDOM);
        assertRejected(base64(sequence), NOT_RANDOM);
        assertRejected(base64(repeated), NOT_RANDOM);
        assertRejected(base64(Arrays.copyOf(randomBytes(10), 32)), NOT_RANDOM);
        assertRejected(base64("The quick brown fox jumps over 1".getBytes(StandardCharsets.US_ASCII)), NOT_RANDOM);
        assertRejected(base64("changeme".repeat(4).getBytes(StandardCharsets.US_ASCII)), NOT_RANDOM);
    }

    @Test
    void longPredictableSecretIsRejected() {
        assertRejected("a".repeat(64), WRONG_LENGTH);
        assertRejected("changeme".repeat(8), WRONG_LENGTH);
        assertRejected(base64("The quick brown fox jumps over the lazy dog 0123456789"
                .getBytes(StandardCharsets.US_ASCII)), WRONG_LENGTH);
    }
}
