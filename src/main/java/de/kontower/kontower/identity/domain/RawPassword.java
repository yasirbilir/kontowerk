package de.kontower.kontower.identity.domain;

import java.nio.charset.StandardCharsets;
import java.util.Objects;

/**
 * A password as the user typed it. It exists only until it is hashed and is never stored.
 * <p>
 * It is not changed in any way; leading and trailing spaces count. The upper limit is in bytes because
 * BCrypt uses at most {@value #MAX_BYTES} bytes, and a letter such as {@code ü} needs two of them.
 */
public record RawPassword(String value) {

    public static final int MIN_LENGTH = 12;
    public static final int MAX_BYTES = 72;

    /** @throws InvalidRegistrationDataException if the password is too short, too long or has control characters */
    public RawPassword {
        Objects.requireNonNull(value, "password must not be null");
        if (value.codePointCount(0, value.length()) < MIN_LENGTH) {
            throw new InvalidRegistrationDataException("password must have at least " + MIN_LENGTH + " characters");
        }
        if (value.getBytes(StandardCharsets.UTF_8).length > MAX_BYTES) {
            throw new InvalidRegistrationDataException(
                    "password must not be longer than " + MAX_BYTES + " bytes in UTF-8");
        }
        // Half of a surrogate pair has no UTF-8 form, so different passwords would get the same bytes.
        if (value.codePoints().anyMatch(
                c -> Character.isISOControl(c) || Character.getType(c) == Character.SURROGATE)) {
            throw new InvalidRegistrationDataException("password contains invalid characters");
        }
    }

    /** Hides the password. */
    @Override
    public String toString() {
        return "RawPassword[hidden]";
    }
}
