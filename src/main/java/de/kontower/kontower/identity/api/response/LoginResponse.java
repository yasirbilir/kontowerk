package de.kontower.kontower.identity.api.response;

import de.kontower.kontower.identity.application.AccessToken;

/**
 * HTTP representation of a successful login. The client sends the token as
 * {@code Authorization: Bearer <accessToken>}.
 */
public record LoginResponse(String accessToken, String tokenType, long expiresInSeconds) {

    public static LoginResponse from(AccessToken token) {
        return new LoginResponse(token.value(), "Bearer", token.lifetime().toSeconds());
    }

    /** Hides the token: Spring logs response bodies with this method at debug level. */
    @Override
    public String toString() {
        return "LoginResponse[hidden]";
    }
}
