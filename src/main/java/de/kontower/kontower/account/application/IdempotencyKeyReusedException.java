package de.kontower.kontower.account.application;

/**
 * Thrown when a source account repeats an idempotency key with a different target, amount or
 * currency. The first transfer stays unchanged and no new one is made.
 */
public class IdempotencyKeyReusedException extends RuntimeException {

    public IdempotencyKeyReusedException() {
        super("the idempotency key was already used for a different transfer");
    }
}
