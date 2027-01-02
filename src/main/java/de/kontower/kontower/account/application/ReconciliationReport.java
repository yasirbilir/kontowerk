package de.kontower.kontower.account.application;

import java.util.List;

/**
 * Result of {@link ReconcileLedgerService#reconcile}.
 *
 * @param total         number of all discrepancies
 * @param discrepancies the first of them; fewer than {@code total} if there are too many to list
 */
public record ReconciliationReport(long total, List<LedgerDiscrepancy> discrepancies) {

    public ReconciliationReport {
        discrepancies = List.copyOf(discrepancies);
        if (total < discrepancies.size()) {
            throw new IllegalArgumentException("total must not be less than the number of listed discrepancies");
        }
    }
}
