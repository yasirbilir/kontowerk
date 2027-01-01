package de.kontower.kontower.identity.application;

import de.kontower.kontower.identity.domain.Email;

/**
 * Port that limits how often passwords can be tried. It does not depend on whether the email address
 * belongs to a user, so the limit reveals nothing, and it never locks a user permanently: otherwise
 * anybody could lock out somebody else.
 */
public interface LoginAttempts {

    /**
     * Counts an attempt before the password is checked. It counts as failed until {@link #succeeded}
     * is called, so parallel requests cannot exceed the limit.
     *
     * @throws TooManyLoginAttemptsException if the limit is reached; this attempt is not counted
     */
    void begin(Email email, String clientAddress);

    /** Takes the attempt back and forgets earlier failures of this client with this address. */
    void succeeded(Email email, String clientAddress);
}
