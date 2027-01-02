package de.kontower.kontower.account.application;

/**
 * Thrown when an idempotency key is repeated for the same account with different content: another
 * amount or currency, or for a transfer another target. The first transfer or deposit stays unchanged
 * and no new one is made.
 */
public class IdempotencyKeyReusedException extends RuntimeException {

    /** @param operation what the key was used for, "transfer" or "deposit" */
    public IdempotencyKeyReusedException(String operation) {
        super("the idempotency key was already used for a different " + operation);
    }
}
