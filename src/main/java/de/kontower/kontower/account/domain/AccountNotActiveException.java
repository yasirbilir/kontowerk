package de.kontower.kontower.account.domain;

/**
 * Thrown when an operation needs an {@code ACTIVE} account but the account is {@code FROZEN} or
 * {@code CLOSED}.
 * <p>
 * It has its own type so that callers can tell this business rule apart from other
 * {@link IllegalStateException}s, which may be internal failures.
 */
public class AccountNotActiveException extends IllegalStateException {

    public AccountNotActiveException(String operation, AccountStatus status) {
        super("cannot " + operation + ": account is " + status);
    }
}
