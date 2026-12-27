package de.kontower.kontower.account.domain;

/**
 * Thrown when the target account of a transfer cannot receive it: it does not exist, is not
 * {@code ACTIVE} or has another currency.
 * <p>
 * The message is deliberately the same in all cases and names no reason, so the sender learns
 * nothing about someone else's account.
 */
public class TargetAccountUnavailableException extends IllegalStateException {

    public TargetAccountUnavailableException() {
        super("the target account cannot receive this transfer");
    }
}
