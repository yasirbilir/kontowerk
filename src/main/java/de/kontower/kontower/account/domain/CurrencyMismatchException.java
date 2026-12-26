package de.kontower.kontower.account.domain;

import java.util.Currency;

/**
 * Thrown when an amount has a different currency than the account it is applied to.
 * <p>
 * It has its own type so that callers can tell this business rule apart from other
 * {@link IllegalArgumentException}s.
 */
public class CurrencyMismatchException extends IllegalArgumentException {

    public CurrencyMismatchException(Currency accountCurrency, Currency amountCurrency) {
        super("currency mismatch: account is in " + accountCurrency.getCurrencyCode()
                + " but amount is in " + amountCurrency.getCurrencyCode());
    }
}
