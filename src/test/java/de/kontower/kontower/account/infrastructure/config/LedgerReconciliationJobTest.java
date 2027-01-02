package de.kontower.kontower.account.infrastructure.config;

import static org.assertj.core.api.Assertions.assertThat;

import de.kontower.kontower.account.application.LedgerDiscrepancy;
import de.kontower.kontower.account.application.LedgerDiscrepancyFinder;
import de.kontower.kontower.account.application.ReconcileLedgerService;
import de.kontower.kontower.account.application.ReconciliationReport;
import de.kontower.kontower.shared.persistence.DirectTransactionRunner;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.scheduling.config.FixedDelayTask;
import org.springframework.scheduling.config.ScheduledTaskHolder;

@ExtendWith(OutputCaptureExtension.class)
class LedgerReconciliationJobTest {

    private static final UUID ID = UUID.fromString("00000000-0000-0000-0000-000000000011");
    private static final LedgerDiscrepancy DISCREPANCY =
            new LedgerDiscrepancy(LedgerDiscrepancy.Type.BALANCE, ID, "5.00 EUR", "6.00 EUR");

    private static ReconcileLedgerService service(LedgerDiscrepancyFinder finder) {
        return new ReconcileLedgerService(finder, new DirectTransactionRunner());
    }

    private static void run(LedgerDiscrepancyFinder finder) {
        new LedgerReconciliationJob(service(finder)).reconcile();
    }

    // --- log ---

    @Test
    void successIsOneInfoLine(CapturedOutput output) {
        run(limit -> new ReconciliationReport(0, List.of()));

        assertThat(output.getOut().lines()).singleElement().asString()
                .contains("INFO").endsWith("Ledger reconciliation found no discrepancies.");
    }

    @Test
    void everyListedDiscrepancyIsAnErrorAfterTheTotal(CapturedOutput output) {
        LedgerDiscrepancy other = new LedgerDiscrepancy(LedgerDiscrepancy.Type.CURRENCY, ID, "EUR", "USD");

        run(limit -> new ReconciliationReport(250, List.of(DISCREPANCY, other)));

        List<String> lines = output.getOut().lines().toList();
        assertThat(lines).hasSize(3).allMatch(line -> line.contains("ERROR"));
        assertThat(lines.get(0)).endsWith("Ledger reconciliation found 250 discrepancies, 2 of them are listed.");
        assertThat(lines.get(1)).endsWith("Ledger discrepancy BALANCE " + ID + ": expected [5.00 EUR], actual [6.00 EUR]");
        assertThat(lines.get(2)).endsWith("Ledger discrepancy CURRENCY " + ID + ": expected [EUR], actual [USD]");
    }

    @Test
    void failedCheckIsLoggedAndNotPassedOn(CapturedOutput output) {
        run(limit -> {
            throw new IllegalStateException("database not reachable");
        });

        assertThat(output).contains("ERROR", "Ledger reconciliation failed.", "database not reachable")
                .doesNotContain("no discrepancies");
    }

    // --- schedule ---

    private final CountDownLatch started = new CountDownLatch(1);
    private final CountDownLatch goOn = new CountDownLatch(1);
    private final ApplicationContextRunner postgresProfile = new ApplicationContextRunner()
            .withUserConfiguration(LedgerReconciliationConfiguration.class)
            .withBean(ReconcileLedgerService.class, () -> service(limit -> {
                started.countDown();
                await(goOn);
                return new ReconciliationReport(1, List.of(DISCREPANCY));
            }))
            .withInitializer(context -> context.getEnvironment().setActiveProfiles("postgres"));

    /** The context is ready although the check has not ended, and stays active after a discrepancy. */
    @Test
    void runsAtStartupInTheBackgroundAndThenEvery24Hours(CapturedOutput output) {
        postgresProfile.run(context -> {
            await(started);
            assertThat(context).hasNotFailed();
            assertThat(output).doesNotContain("Ledger reconciliation found");

            goOn.countDown();
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
            while (!output.getOut().contains("Ledger discrepancy BALANCE")) {
                assertThat(System.nanoTime()).as("the result was not logged").isLessThan(deadline);
                Thread.sleep(10);
            }
            assertThat(context.getSourceApplicationContext().isActive()).isTrue();
            assertThat(context.getBean(ScheduledTaskHolder.class).getScheduledTasks()).singleElement()
                    .satisfies(task -> assertThat(task.getTask()).isInstanceOfSatisfying(FixedDelayTask.class,
                            delayed -> assertThat(delayed.getIntervalDuration()).isEqualTo(Duration.ofHours(24))));
        });
    }

    @Test
    void canBeSwitchedOffAndNeedsThePostgresProfile() {
        postgresProfile.withPropertyValues("kontower.ledger-reconciliation.enabled=false")
                .run(context -> assertThat(context).doesNotHaveBean(LedgerReconciliationJob.class));
        new ApplicationContextRunner().withUserConfiguration(LedgerReconciliationConfiguration.class)
                .run(context -> assertThat(context).hasNotFailed().doesNotHaveBean(LedgerReconciliationJob.class));
    }

    private static void await(CountDownLatch latch) {
        try {
            assertThat(latch.await(10, TimeUnit.SECONDS)).isTrue();
        } catch (InterruptedException e) {
            throw new IllegalStateException(e);
        }
    }
}
