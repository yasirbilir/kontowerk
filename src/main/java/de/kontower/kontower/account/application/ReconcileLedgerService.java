package de.kontower.kontower.account.application;

import de.kontower.kontower.shared.application.TransactionRunner;
import java.util.Objects;

/**
 * Use case: check whether the ledger explains every balance and contains every deposit and transfer.
 * <p>
 * It only reports. A discrepancy is never corrected automatically, because only a person can find out which
 * of the two sides is wrong. The read-only transaction of the {@link TransactionRunner} makes sure that
 * nothing is changed: PostgreSQL rejects every write in it.
 */
public class ReconcileLedgerService {

    /** More would not help anybody; the total is reported as well. */
    static final int MAX_LISTED = 100;

    private final LedgerDiscrepancyFinder discrepancyFinder;
    private final TransactionRunner transactionRunner;

    public ReconcileLedgerService(LedgerDiscrepancyFinder discrepancyFinder, TransactionRunner transactionRunner) {
        this.discrepancyFinder = Objects.requireNonNull(discrepancyFinder, "discrepancyFinder must not be null");
        this.transactionRunner = Objects.requireNonNull(transactionRunner, "transactionRunner must not be null");
    }

    /** Returns the number of all discrepancies and the first {@value #MAX_LISTED} of them. */
    public ReconciliationReport reconcile() {
        return transactionRunner.inReadOnlyTransaction(() -> discrepancyFinder.find(MAX_LISTED));
    }
}
