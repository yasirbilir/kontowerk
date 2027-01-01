package de.kontower.kontower.identity.application;

/**
 * Thrown when a login is refused. The reason is deliberately not given: unknown address, wrong
 * password, locked user and blocked customer must look the same from outside.
 */
public class LoginFailedException extends RuntimeException {

    public LoginFailedException() {
        super("email or password is wrong, or the user may not log in");
    }
}
