package de.kontower.kontower.account.application;

/**
 * Port that compares the ledger with the accounts, deposits and transfers. Implemented by an adapter in the
 * infrastructure layer, because the comparison reads whole tables.
 */
public interface LedgerDiscrepancyFinder {

    /**
     * Looks for every {@link LedgerDiscrepancy.Type} and changes nothing. All data must be read as it was at
     * one single moment; otherwise a deposit or transfer that is stored meanwhile looks like a discrepancy.
     *
     * @param limit maximum number of listed discrepancies, at least 1; the total counts all of them
     */
    ReconciliationReport find(int limit);
}
