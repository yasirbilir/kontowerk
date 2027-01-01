package de.kontower.kontower.identity.application;

import java.time.Duration;
import java.util.Objects;

/** Thrown when a login is refused without checking the password, because too many attempts failed. */
public class TooManyLoginAttemptsException extends RuntimeException {

    private final Duration retryAfter;

    public TooManyLoginAttemptsException(Duration retryAfter) {
        super("too many failed login attempts");
        this.retryAfter = Objects.requireNonNull(retryAfter, "retryAfter must not be null");
    }

    /** How long the client has to wait. */
    public Duration retryAfter() {
        return retryAfter;
    }
}
