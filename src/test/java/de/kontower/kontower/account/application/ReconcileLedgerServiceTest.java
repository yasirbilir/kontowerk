package de.kontower.kontower.account.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class ReconcileLedgerServiceTest {

    private static final LedgerDiscrepancy DISCREPANCY =
            new LedgerDiscrepancy(LedgerDiscrepancy.Type.BALANCE, UUID.randomUUID(), "5.00 EUR", "6.00 EUR");

    private final RecordingTransactionRunner transactions = new RecordingTransactionRunner();

    @Test
    void returnsWhatIsFoundInOneReadOnlyTransaction() {
        ReconciliationReport found = new ReconciliationReport(1, List.of(DISCREPANCY));
        ReconcileLedgerService service = new ReconcileLedgerService(limit -> {
            assertThat(limit).isEqualTo(100);
            assertThat(transactions.isActive()).isTrue();
            return found;
        }, transactions);

        assertThat(service.reconcile()).isSameAs(found);

        assertThat(transactions.readOnlyTransactions).isEqualTo(1);
        assertThat(transactions.readWriteTransactions).isZero();
    }

    @Test
    void reportCannotListMoreThanItsTotal() {
        assertThatThrownBy(() -> new ReconciliationReport(0, List.of(DISCREPANCY)))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void rejectsMissingDependencies() {
        assertThatThrownBy(() -> new ReconcileLedgerService(null, transactions))
                .isInstanceOf(NullPointerException.class).hasMessage("discrepancyFinder must not be null");
        assertThatThrownBy(() -> new ReconcileLedgerService(limit -> null, null))
                .isInstanceOf(NullPointerException.class).hasMessage("transactionRunner must not be null");
    }
}
