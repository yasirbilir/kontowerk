package de.kontower.kontower.account.api.request;

import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import java.math.BigDecimal;
import java.util.Currency;

/**
 * HTTP request body for {@code POST /accounts/{accountId}/transfers}.
 *
 * @param targetIban IBAN of the receiving KontoWerk account; spaces and lower case are allowed
 * @param amount     amount to transfer; more than two decimal places are rejected, never rounded
 * @param currency   ISO 4217 code of the amount, e.g. {@code EUR}
 */
public record TransferRequest(
        @NotNull String targetIban,
        @NotNull @Positive @Digits(integer = 12, fraction = 2) BigDecimal amount,
        @NotNull Currency currency) {
}
