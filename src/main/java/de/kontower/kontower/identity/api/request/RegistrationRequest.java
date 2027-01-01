package de.kontower.kontower.identity.api.request;

import jakarta.validation.constraints.NotNull;
import java.time.LocalDate;

/**
 * HTTP request body for {@code POST /registrations}. It has no role: the application always assigns
 * {@code CUSTOMER}, and a {@code role} sent by a client is ignored.
 * <p>
 * Only missing values are checked here. All other rules are checked by the domain, because Spring's
 * validation errors contain the rejected value and can end up in the log.
 *
 * @param dateOfBirth ISO 8601 date, e.g. {@code 1990-05-17}
 */
public record RegistrationRequest(
        @NotNull String email,
        @NotNull String password,
        @NotNull String firstName,
        @NotNull String lastName,
        @NotNull LocalDate dateOfBirth) {

    /** Hides all values: Spring logs request bodies with this method at debug level. */
    @Override
    public String toString() {
        return "RegistrationRequest[hidden]";
    }
}
