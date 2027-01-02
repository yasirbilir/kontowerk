package de.kontower.kontower.account.infrastructure.config;

import de.kontower.kontower.account.application.LedgerDiscrepancy;
import de.kontower.kontower.account.application.ReconcileLedgerService;
import de.kontower.kontower.account.application.ReconciliationReport;
import java.util.Objects;
import java.util.concurrent.TimeUnit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;

/**
 * Runs {@link ReconcileLedgerService} when the application starts and then every 24 hours, and writes the
 * result to the log. It runs in its own thread, so the application does not wait for it.
 * <p>
 * Neither a discrepancy nor a failed check stops the application: one wrong account must not stop the whole
 * bank. Every application instance runs its own check, so the same discrepancy can be logged several times.
 * That is harmless, because the check only reads.
 */
class LedgerReconciliationJob {

    private static final Logger log = LoggerFactory.getLogger(LedgerReconciliationJob.class);

    private final ReconcileLedgerService reconcileLedgerService;

    LedgerReconciliationJob(ReconcileLedgerService reconcileLedgerService) {
        this.reconcileLedgerService =
                Objects.requireNonNull(reconcileLedgerService, "reconcileLedgerService must not be null");
    }

    /** The 24 hours start when the check has ended, so two checks never overlap. */
    @Scheduled(fixedDelay = 24, timeUnit = TimeUnit.HOURS)
    void reconcile() {
        ReconciliationReport report;
        try {
            report = reconcileLedgerService.reconcile();
        } catch (RuntimeException e) {
            log.error("Ledger reconciliation failed. The next one is in 24 hours.", e);
            return;
        }
        if (report.total() == 0) {
            log.info("Ledger reconciliation found no discrepancies.");
            return;
        }
        log.error("Ledger reconciliation found {} discrepancies, {} of them are listed.",
                report.total(), report.discrepancies().size());
        for (LedgerDiscrepancy discrepancy : report.discrepancies()) {
            log.error("Ledger discrepancy {} {}: expected [{}], actual [{}]",
                    discrepancy.type(), discrepancy.id(), discrepancy.expected(), discrepancy.actual());
        }
    }
}
