package de.kontower.kontower.identity.application;

import de.kontower.kontower.identity.domain.PasswordHash;
import de.kontower.kontower.identity.domain.RawPassword;

/**
 * Port for hashing passwords. That a password must be hashed is part of the use case; the algorithm is
 * a technical detail of the infrastructure layer.
 */
public interface PasswordHasher {

    /** Returns a salted hash: the same password gives a different hash each time. Slow on purpose. */
    PasswordHash hash(RawPassword password);

    /**
     * Returns whether the hash was made from this password. As slow as {@link #hash}. The password is
     * plain text and not a {@link RawPassword}, so a later change of the rules locks nobody out.
     */
    boolean matches(String password, PasswordHash hash);
}
