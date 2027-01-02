package de.kontower.kontower.account.domain;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Objects;
import java.util.UUID;

/**
 * Record of a completed deposit into an account. It never changes.
 * <p>
 * {@code balanceAfter} is the balance right after this deposit, so that a repeated request can be
 * answered with the result of the first one. It is not the current balance, which only
 * {@link Account#balance()} knows.
 * <p>
 * As in {@link Transfer}, {@code executedAt} is cut to microseconds, the precision PostgreSQL stores,
 * and {@code idempotencyKey} is chosen by the client and identifies repeated requests for the same
 * account.
 */
public record Deposit(UUID id, UUID accountId, Money amount, Money balanceAfter, Instant executedAt,
        UUID idempotencyKey) {

    public Deposit {
        Objects.requireNonNull(id, "id must not be null");
        Objects.requireNonNull(accountId, "accountId must not be null");
        Objects.requireNonNull(amount, "amount must not be null");
        Objects.requireNonNull(balanceAfter, "balanceAfter must not be null");
        Objects.requireNonNull(executedAt, "executedAt must not be null");
        Objects.requireNonNull(idempotencyKey, "idempotencyKey must not be null");
        if (amount.amount().signum() == 0) {
            throw new IllegalArgumentException("amount must be positive");
        }
        if (!amount.currency().equals(balanceAfter.currency())) {
            throw new IllegalArgumentException("amount and balanceAfter must have the same currency");
        }
        if (balanceAfter.amount().compareTo(amount.amount()) < 0) {
            throw new IllegalArgumentException("balanceAfter must not be less than amount");
        }
        executedAt = executedAt.truncatedTo(ChronoUnit.MICROS);
    }

    /** Returns {@code true} if a request with these values asks for exactly this deposit. */
    public boolean hasSameContent(UUID accountId, Money amount) {
        return this.accountId.equals(accountId) && this.amount.equals(amount);
    }
}
