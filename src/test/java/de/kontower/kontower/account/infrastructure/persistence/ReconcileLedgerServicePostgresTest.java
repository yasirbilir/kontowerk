package de.kontower.kontower.account.infrastructure.persistence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.kontower.kontower.account.application.DepositService;
import de.kontower.kontower.account.application.LedgerDiscrepancy;
import de.kontower.kontower.account.application.LedgerDiscrepancyFinder;
import de.kontower.kontower.account.application.OpenAccountService;
import de.kontower.kontower.account.application.ReconcileLedgerService;
import de.kontower.kontower.account.application.ReconciliationReport;
import de.kontower.kontower.account.application.TransferService;
import de.kontower.kontower.account.domain.Account;
import de.kontower.kontower.account.domain.Money;
import de.kontower.kontower.customer.application.CreateCustomerService;
import de.kontower.kontower.shared.application.ConcurrencyConflictException;
import de.kontower.kontower.shared.application.TransactionRunner;
import de.kontower.kontower.support.customer.TestCustomers;
import de.kontower.kontower.support.identity.TestCallers;
import de.kontower.kontower.support.postgres.PostgresIntegrationTest;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Currency;
import java.util.List;
import java.util.Queue;
import java.util.Random;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;

/**
 * {@link ReconcileLedgerService} with the real services. Other tests store accounts without a ledger in the
 * same database, so these tests only look at their own accounts, deposits and transfers.
 */
@PostgresIntegrationTest
class ReconcileLedgerServicePostgresTest {

    @Autowired
    private ReconcileLedgerService reconcileLedgerService;

    @Autowired
    private LedgerDiscrepancyFinder finder;

    @Autowired
    private TransactionRunner transactionRunner;

    @Autowired
    private OpenAccountService openAccountService;

    @Autowired
    private CreateCustomerService createCustomerService;

    @Autowired
    private DepositService depositService;

    @Autowired
    private TransferService transferService;

    @Autowired
    private JdbcClient jdbc;

    @Test
    void applicationCanReconcile() {
        ReconciliationReport report = reconcileLedgerService.reconcile();

        assertThat(report.discrepancies()).hasSizeLessThanOrEqualTo(100);
        assertThat(report.total()).isGreaterThanOrEqualTo(report.discrepancies().size());
    }

    /** Not only the query, but the transaction itself makes sure that nothing is changed. */
    @ParameterizedTest
    @ValueSource(strings = {
            "INSERT INTO ledger_transaction SELECT * FROM ledger_transaction WHERE false",
            "UPDATE account SET balance_amount = 0 WHERE false",
            "DELETE FROM deposit WHERE false"})
    void nothingCanBeWrittenWhileReconciling(String sql) {
        ReconcileLedgerService writing = new ReconcileLedgerService(limit -> {
            jdbc.sql(sql).update();
            return new ReconciliationReport(0, List.of());
        }, transactionRunner);

        assertThatThrownBy(writing::reconcile).hasStackTraceContaining("in a read-only transaction");
    }

    /** Deposits and transfers are committed all the time while the ledger is compared again and again. */
    @Test
    void parallelDepositsAndTransfersAreNeverReported() throws Exception {
        int movements = 500;
        List<Account> accounts = new ArrayList<>();
        Set<UUID> ownIds = ConcurrentHashMap.newKeySet();
        for (int i = 0; i < 3; i++) {
            Account account = openAccountService.openAccount(
                    TestCallers.employee(), TestCustomers.newCustomer(createCustomerService));
            accounts.add(account);
            ownIds.add(account.id());
            ownIds.add(deposit(account, "1000.00"));
        }
        int enough = ownIds.size() + movements;
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(30);
        AtomicBoolean finished = new AtomicBoolean();
        Queue<LedgerDiscrepancy> found = new ConcurrentLinkedQueue<>();
        try (ExecutorService clients = Executors.newFixedThreadPool(4)) {
            List<Future<?>> running = new ArrayList<>();
            try {
                for (int client = 0; client < 4; client++) {
                    Random random = new Random(client);
                    running.add(clients.submit(() -> {
                        while (!finished.get()) {
                            moveMoney(accounts, random, ownIds);
                        }
                    }));
                }
                while (ownIds.size() < enough) {
                    assertThat(System.nanoTime()).as("the clients are too slow").isLessThan(deadline);
                    found.addAll(transactionRunner.inReadOnlyTransaction(() -> finder.find(Integer.MAX_VALUE))
                            .discrepancies());
                }
            } finally {
                finished.set(true);
            }
            for (Future<?> client : running) {
                client.get(20, TimeUnit.SECONDS);
            }
        }

        assertThat(found).filteredOn(discrepancy -> ownIds.contains(discrepancy.id())
                || discrepancy.type() == LedgerDiscrepancy.Type.LEDGER_TRANSACTION).isEmpty();
    }

    private void moveMoney(List<Account> accounts, Random random, Set<UUID> ids) {
        Account from = accounts.get(random.nextInt(accounts.size()));
        Account to = accounts.get(random.nextInt(accounts.size()));
        try {
            ids.add(from == to ? deposit(from, "1.00") : transferService.transfer(
                    TestCallers.customer(from.customerId()), from.id(), to.iban(), eur("0.50"), UUID.randomUUID()).id());
        } catch (ConcurrencyConflictException e) {
            // Nothing was stored; the next round makes another one.
        }
    }

    private UUID deposit(Account account, String amount) {
        return depositService.deposit(TestCallers.employee(), account.id(), eur(amount), UUID.randomUUID()).deposit().id();
    }

    private static Money eur(String amount) {
        return Money.of(new BigDecimal(amount), Currency.getInstance("EUR"));
    }
}
