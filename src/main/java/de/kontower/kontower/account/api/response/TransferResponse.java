package de.kontower.kontower.account.api.response;

import de.kontower.kontower.account.domain.Iban;
import de.kontower.kontower.account.domain.Transfer;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/**
 * HTTP representation of a transfer as seen by one of its two accounts. Of the other account it
 * contains only the IBAN: no id, customer, balance or status.
 */
public record TransferResponse(
        UUID transferId,
        Direction direction,
        String counterpartyIban,
        BigDecimal amount,
        String currency,
        Instant executedAt) {

    public enum Direction { OUTGOING, INCOMING }

    /** @param accountId the account that looks at the transfer, either its source or its target */
    public static TransferResponse from(Transfer transfer, UUID accountId) {
        boolean outgoing = transfer.sourceAccountId().equals(accountId);
        Iban counterparty = outgoing ? transfer.targetIban() : transfer.sourceIban();
        return new TransferResponse(
                transfer.id(),
                outgoing ? Direction.OUTGOING : Direction.INCOMING,
                counterparty.value(),
                transfer.amount().amount(),
                transfer.amount().currency().getCurrencyCode(),
                transfer.executedAt());
    }
}
