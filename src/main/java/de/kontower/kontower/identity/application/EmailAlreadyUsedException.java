package de.kontower.kontower.identity.application;

/** Thrown when another user already has the email address. The message does not contain the address. */
public class EmailAlreadyUsedException extends RuntimeException {

    public EmailAlreadyUsedException() {
        super("the email address is already used");
    }
}
