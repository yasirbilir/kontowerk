package de.kontower.kontower.identity.application;

import java.util.UUID;

/** Port for creating access tokens. The format and the signature are details of the infrastructure layer. */
public interface TokenIssuer {

    /** Issues a token that identifies the user and nothing else, in particular not the role. */
    AccessToken issue(UUID userId);
}
