package de.kontower.kontower.account.domain;

/** Thrown when the source and the target of a transfer are the same account. */
public class SameAccountTransferException extends IllegalArgumentException {

    public SameAccountTransferException() {
        super("source and target account must be different");
    }
}
