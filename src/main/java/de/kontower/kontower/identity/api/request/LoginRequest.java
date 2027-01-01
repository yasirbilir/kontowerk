package de.kontower.kontower.identity.api.request;

import jakarta.validation.constraints.NotNull;

/** HTTP request body for {@code POST /login}. */
public record LoginRequest(@NotNull String email, @NotNull String password) {

    /** Hides all values: Spring logs request bodies with this method at debug level. */
    @Override
    public String toString() {
        return "LoginRequest[hidden]";
    }
}
