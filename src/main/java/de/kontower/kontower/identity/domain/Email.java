package de.kontower.kontower.identity.domain;

import java.util.Locale;
import java.util.Objects;
import java.util.regex.Pattern;

/**
 * Normalized email address: no surrounding whitespace, lower case. Two spellings that differ only in
 * these points are equal, so they belong to the same user.
 * <p>
 * <b>ASCII only:</b> international addresses such as {@code jörg@example.de} are rejected. Unicode has
 * letters that look the same and several spellings of one letter, so uniqueness would need more rules.
 * A domain with special characters can be entered in its ASCII form ({@code xn--...}).
 * <p>
 * Provider rules are not applied: {@code a.b@} and {@code ab@}, or {@code a+x@} and {@code a@}, are
 * different addresses. The format check finds typing errors; only a message can prove that an address exists.
 */
public record Email(String value) {

    public static final int MAX_LENGTH = 254;
    private static final int MAX_LOCAL_PART_LENGTH = 64;

    private static final String ATOM = "[A-Za-z0-9!#$%&'*+/=?^_`{|}~-]+";
    private static final String LABEL = "[A-Za-z0-9](?:[A-Za-z0-9-]{0,61}[A-Za-z0-9])?";
    private static final Pattern FORMAT =
            Pattern.compile(ATOM + "(?:\\." + ATOM + ")*@" + LABEL + "(?:\\." + LABEL + ")+");

    /** @throws InvalidRegistrationDataException if the value is not a valid ASCII email address */
    public Email {
        value = Objects.requireNonNull(value, "email must not be null").strip();
        // Checked before the conversion: some other letters, e.g. the Kelvin sign, become ASCII in lower case.
        if (value.length() > MAX_LENGTH || value.indexOf('@') > MAX_LOCAL_PART_LENGTH
                || !FORMAT.matcher(value).matches()) {
            throw new InvalidRegistrationDataException("email is not a valid address");
        }
        value = value.toLowerCase(Locale.ROOT);
    }

    /** Hides the address, which is personal data. */
    @Override
    public String toString() {
        return "Email[hidden]";
    }
}
