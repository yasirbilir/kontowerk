package de.kontower.kontower.account.infrastructure.persistence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.kontower.kontower.account.application.DepositRepository;
import de.kontower.kontower.account.application.DepositResult;
import de.kontower.kontower.account.application.DepositService;
import de.kontower.kontower.account.application.LedgerRepository;
import de.kontower.kontower.account.domain.Account;
import de.kontower.kontower.account.domain.AccountStatus;
import de.kontower.kontower.account.domain.Deposit;
import de.kontower.kontower.account.domain.Iban;
import de.kontower.kontower.account.domain.LedgerTransaction;
import de.kontower.kontower.account.domain.Money;
import de.kontower.kontower.shared.persistence.DirectTransactionRunner;
import de.kontower.kontower.support.identity.TestCallers;
import java.math.BigDecimal;
import java.time.Clock;
import java.util.Collections;
import java.util.Currency;
import java.util.HashSet;
import java.util.Queue;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** {@link DepositService} with the in-memory repositories: rollback and parallel requests. */
class DepositServiceInMemoryTest {

    private final InMemoryAccountRepository accounts = new InMemoryAccountRepository();
    private final InMemoryDepositRepository deposits = new InMemoryDepositRepository();
    private final InMemoryLedgerRepository ledger = new InMemoryLedgerRepository();
    private final DirectTransactionRunner runner = new DirectTransactionRunner(accounts, deposits, ledger);
    private final UUID accountId = UUID.randomUUID();
    private final UUID key = UUID.randomUUID();

    @BeforeEach
    void storeAccount() {
        accounts.save(new Account(accountId, UUID.randomUUID(), Iban.of("DE66100200300010000001"), eur("100.00"),
                AccountStatus.ACTIVE));
    }

    @Test
    void failureBeforeTheDepositIsStoredRestoresTheBalanceAndTheKeyCanBeUsedAgain() {
        assertFailureLeavesNothingBehind(service(new ForwardingDepositRepository(deposits) {
            @Override
            public void save(Deposit deposit) {
                throw new IllegalStateException("storage failed");
            }
        }, ledger));
    }

    @Test
    void failureAfterTheDepositIsStoredRemovesItAgain() {
        assertFailureLeavesNothingBehind(service(new ForwardingDepositRepository(deposits) {
            @Override
            public void save(Deposit deposit) {
                super.save(deposit);
                throw new IllegalStateException("storage failed");
            }
        }, ledger));
    }

    @Test
    void failureBeforeTheLedgerIsStoredRestoresTheBalanceAndTheDeposit() {
        assertFailureLeavesNothingBehind(service(deposits, new ForwardingLedgerRepository(ledger) {
            @Override
            public void save(LedgerTransaction transaction) {
                throw new IllegalStateException("storage failed");
            }
        }));
    }

    @Test
    void failureAfterTheLedgerIsStoredRemovesEverythingAgain() {
        AtomicReference<UUID> ledgerTransactionId = new AtomicReference<>();
        assertFailureLeavesNothingBehind(service(deposits, new ForwardingLedgerRepository(ledger) {
            @Override
            public void save(LedgerTransaction transaction) {
                super.save(transaction);
                ledgerTransactionId.set(transaction.id());
                throw new IllegalStateException("storage failed");
            }
        }));
        assertThat(ledger.findById(ledgerTransactionId.get())).isEmpty();
    }

    private void assertFailureLeavesNothingBehind(DepositService failing) {
        assertThatThrownBy(() -> deposit(failing)).hasMessage("storage failed");

        assertThat(balance()).isEqualTo(eur("100.00"));
        assertThat(deposits.findByIdempotencyKey(accountId, key)).isEmpty();

        deposit(service(deposits, ledger));

        assertThat(balance()).isEqualTo(eur("110.00"));
        assertThat(deposits.findByIdempotencyKey(accountId, key)).isPresent();
    }

    @Test
    void parallelRequestsWithTheSameKeyAddTheMoneyOnce() throws Exception {
        Queue<UUID> posted = new ConcurrentLinkedQueue<>();
        DepositService service = service(deposits, new ForwardingLedgerRepository(ledger) {
            @Override
            public void save(LedgerTransaction transaction) {
                super.save(transaction);
                posted.add(transaction.id());
            }
        });
        Callable<Deposit> request = () -> deposit(service).deposit();

        Set<Deposit> results = new HashSet<>();
        try (ExecutorService executor = Executors.newFixedThreadPool(8)) {
            for (Future<Deposit> result : executor.invokeAll(Collections.nCopies(8, request))) {
                results.add(result.get());
            }
        }

        assertThat(results).hasSize(1);
        assertThat(posted).hasSize(1);
        assertThat(ledger.findById(posted.element()).orElseThrow().depositId())
                .isEqualTo(results.iterator().next().id());
        assertThat(balance()).isEqualTo(eur("110.00"));
    }

    private DepositResult deposit(DepositService service) {
        return service.deposit(TestCallers.employee(), accountId, eur("10.00"), key);
    }

    private DepositService service(DepositRepository depositRepository, LedgerRepository ledgerRepository) {
        return new DepositService(accounts, depositRepository, ledgerRepository, runner, Clock.systemUTC());
    }

    private Money balance() {
        return accounts.findById(accountId).orElseThrow().balance();
    }

    private static Money eur(String amount) {
        return Money.of(new BigDecimal(amount), Currency.getInstance("EUR"));
    }
}
