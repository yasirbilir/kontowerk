package de.kontower.kontower.identity.domain;

/** Whether a user may log in. Independent of the status of the customer the user belongs to. */
public enum UserStatus {
    ACTIVE,
    LOCKED
}
