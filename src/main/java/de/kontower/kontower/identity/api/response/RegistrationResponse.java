package de.kontower.kontower.identity.api.response;

import de.kontower.kontower.identity.domain.User;
import java.util.UUID;

/**
 * HTTP representation of a completed registration. Never contains the password or its hash.
 */
public record RegistrationResponse(UUID userId, UUID customerId, String email, String role, String status) {

    public static RegistrationResponse from(User user) {
        return new RegistrationResponse(
                user.id(),
                user.customerId().orElseThrow(),
                user.email().value(),
                user.role().name(),
                user.status().name());
    }

    /** Hides the email address, because Spring logs response bodies with this method at debug level. */
    @Override
    public String toString() {
        return "RegistrationResponse[userId=" + userId + "]";
    }
}
