package de.kontower.kontower.identity.infrastructure.security;

import java.security.SecureRandom;
import java.util.Arrays;
import java.util.Base64;
import java.util.stream.IntStream;
import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;

/**
 * The secret that signs access tokens. Whoever knows or guesses it can act as any user, and a token
 * can be used to test guesses offline.
 * <p>
 * {@link #parse} accepts only the format of <code>openssl rand -base64 32</code>: the canonical Base64
 * encoding, with padding, of exactly {@value #BYTES} bytes. Letters and digits alone are valid Base64
 * too, so without this a typed sentence of the right length would be accepted. Values that are obviously
 * not random are rejected as well: encoded text, repetitions and sequences. A random value fails these
 * checks with a probability far below one in a billion.
 * <p>
 * This finds mistakes, but it does not prove that a value is random. Nobody can see that from the value
 * itself: a predictable one can have the right format. Messages never contain the value.
 */
public final class JwtSecret {

    static final int BYTES = 32;
    /** 32 random bytes contain about 30 different values. */
    private static final int MIN_DIFFERENT_VALUES = 20;
    private static final String HINT = "; create one with: openssl rand -base64 32";

    private JwtSecret() {
    }

    /** A new random secret. Tokens become invalid when the application stops. */
    public static SecretKey random() {
        byte[] bytes = new byte[BYTES];
        new SecureRandom().nextBytes(bytes);
        return key(bytes);
    }

    /** @throws IllegalArgumentException if the value has another format or is obviously not random */
    public static SecretKey parse(String base64) {
        // A line break at the end is common when the value comes from a file.
        String value = base64.strip();
        byte[] bytes;
        try {
            bytes = Base64.getDecoder().decode(value);
        } catch (IllegalArgumentException e) {
            // Without the cause: its message contains a character of the secret.
            throw new IllegalArgumentException("the JWT secret is not valid Base64" + HINT);
        }
        if (bytes.length != BYTES) {
            throw new IllegalArgumentException("the JWT secret must have exactly " + BYTES + " bytes" + HINT);
        }
        // The decoder also accepts a missing padding and ignores unused bits of the last character.
        if (!Base64.getEncoder().encodeToString(bytes).equals(value)) {
            throw new IllegalArgumentException("the JWT secret is not canonical Base64" + HINT);
        }
        if (isText(bytes) || isRepetition(bytes) || differentValues(bytes) < MIN_DIFFERENT_VALUES
                || differentValues(steps(bytes)) < MIN_DIFFERENT_VALUES) {
            throw new IllegalArgumentException("the JWT secret is not random" + HINT);
        }
        return key(bytes);
    }

    private static SecretKey key(byte[] bytes) {
        return new SecretKeySpec(bytes, "HmacSHA256");
    }

    /** Only printable ASCII: a password or sentence that was converted to Base64. */
    private static boolean isText(byte[] bytes) {
        return IntStream.range(0, bytes.length).allMatch(i -> bytes[i] >= ' ' && bytes[i] <= '~');
    }

    /** A block that appears at least twice, one after the other. */
    private static boolean isRepetition(byte[] bytes) {
        return IntStream.rangeClosed(1, bytes.length / 2).anyMatch(
                length -> Arrays.equals(bytes, length, bytes.length, bytes, 0, bytes.length - length));
    }

    private static long differentValues(byte[] bytes) {
        return IntStream.range(0, bytes.length).map(i -> bytes[i]).distinct().count();
    }

    /** The differences between neighbours; they are all equal in a sequence such as 1, 2, 3. */
    private static byte[] steps(byte[] bytes) {
        byte[] steps = new byte[bytes.length - 1];
        for (int i = 0; i < steps.length; i++) {
            steps[i] = (byte) (bytes[i + 1] - bytes[i]);
        }
        return steps;
    }
}
