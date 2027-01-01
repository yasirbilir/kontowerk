package de.kontower.kontower.identity.application;

import java.time.Duration;
import java.util.Objects;

/** Proof of a successful login that the client sends with every request. */
public record AccessToken(String value, Duration lifetime) {

    public AccessToken {
        Objects.requireNonNull(value, "value must not be null");
        Objects.requireNonNull(lifetime, "lifetime must not be null");
    }

    /** Hides the token: whoever has it can act as the user. */
    @Override
    public String toString() {
        return "AccessToken[hidden]";
    }
}
