package de.kontower.kontower.account.domain;

/**
 * Thrown when an account's balance is too low for a withdrawal or transfer.
 * <p>
 * The message contains no amounts, so it can be shown to a client without revealing the balance.
 */
public class InsufficientFundsException extends IllegalStateException {

    public InsufficientFundsException() {
        super("insufficient funds");
    }
}
