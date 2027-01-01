package de.kontower.kontower.identity.domain;

import java.util.Objects;
import java.util.regex.Pattern;

/**
 * A hashed password with the name of its algorithm in front, e.g. <code>{bcrypt}$2a$10$...</code>.
 * <p>
 * The prefix allows a change of the algorithm later. It is required, so an ordinary password that is
 * passed here by mistake is rejected instead of stored.
 */
public record PasswordHash(String value) {

    public static final int MAX_LENGTH = 255;

    private static final Pattern FORMAT = Pattern.compile("\\{[A-Za-z0-9@_.-]+}.+");

    public PasswordHash {
        Objects.requireNonNull(value, "password hash must not be null");
        if (value.length() > MAX_LENGTH || !FORMAT.matcher(value).matches()) {
            throw new IllegalArgumentException("not a password hash with an algorithm prefix");
        }
    }

    /** Hides the hash: with it, passwords could be guessed offline. */
    @Override
    public String toString() {
        return "PasswordHash[hidden]";
    }
}
