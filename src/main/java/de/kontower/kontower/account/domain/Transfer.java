package de.kontower.kontower.account.domain;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Objects;
import java.util.UUID;

/**
 * Record of a completed transfer between two accounts. It never changes.
 * <p>
 * {@code executedAt} is cut to microseconds, the precision PostgreSQL stores, so a transfer is
 * equal to itself after it was stored and read again. {@code idempotencyKey} is chosen by the
 * client and identifies repeated requests of the same source account.
 */
public record Transfer(UUID id, UUID sourceAccountId, Iban sourceIban, UUID targetAccountId, Iban targetIban,
        Money amount, Instant executedAt, UUID idempotencyKey) {

    public Transfer {
        Objects.requireNonNull(id, "id must not be null");
        Objects.requireNonNull(sourceAccountId, "sourceAccountId must not be null");
        Objects.requireNonNull(sourceIban, "sourceIban must not be null");
        Objects.requireNonNull(targetAccountId, "targetAccountId must not be null");
        Objects.requireNonNull(targetIban, "targetIban must not be null");
        Objects.requireNonNull(amount, "amount must not be null");
        Objects.requireNonNull(executedAt, "executedAt must not be null");
        Objects.requireNonNull(idempotencyKey, "idempotencyKey must not be null");
        if (sourceAccountId.equals(targetAccountId) || sourceIban.equals(targetIban)) {
            throw new SameAccountTransferException();
        }
        if (amount.amount().signum() == 0) {
            throw new IllegalArgumentException("amount must be positive");
        }
        executedAt = executedAt.truncatedTo(ChronoUnit.MICROS);
    }

    /** Returns {@code true} if a request with these values asks for exactly this transfer. */
    public boolean hasSameContent(UUID sourceAccountId, Iban targetIban, Money amount) {
        return this.sourceAccountId.equals(sourceAccountId)
                && this.targetIban.equals(targetIban)
                && this.amount.equals(amount);
    }
}
