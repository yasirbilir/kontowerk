package de.kontower.kontower.account.infrastructure.persistence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.kontower.kontower.account.application.AccountRepository;
import de.kontower.kontower.account.application.TransferRepository;
import de.kontower.kontower.account.application.TransferService;
import de.kontower.kontower.account.domain.Account;
import de.kontower.kontower.account.domain.AccountStatus;
import de.kontower.kontower.account.domain.Iban;
import de.kontower.kontower.account.domain.Money;
import de.kontower.kontower.account.domain.Transfer;
import de.kontower.kontower.shared.application.Caller;
import de.kontower.kontower.shared.persistence.DirectTransactionRunner;
import java.math.BigDecimal;
import java.time.Clock;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Currency;
import java.util.HashSet;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

/** {@link TransferService} with the real in-memory adapters: no transfer may be half finished. */
@Timeout(60)
class TransferServiceInMemoryTest {

    private static final Currency EUR = Currency.getInstance("EUR");
    private static final Iban IBAN_A = Iban.of("DE66100200300010000001");
    private static final Iban IBAN_B = Iban.of("DE39100200300010000002");

    private final InMemoryAccountRepository accounts = new InMemoryAccountRepository();
    private final InMemoryTransferRepository transfers = new InMemoryTransferRepository();
    private final DirectTransactionRunner runner = new DirectTransactionRunner(accounts, transfers);
    private final UUID a = UUID.randomUUID();
    private final UUID b = UUID.randomUUID();
    private final UUID customerOfA = UUID.randomUUID();
    private final UUID customerOfB = UUID.randomUUID();
    private final UUID key = UUID.randomUUID();

    @BeforeEach
    void storeAccounts() {
        accounts.save(new Account(a, customerOfA, IBAN_A, eur("100.00"), AccountStatus.ACTIVE));
        accounts.save(new Account(b, customerOfB, IBAN_B, eur("100.00"), AccountStatus.ACTIVE));
    }

    private Caller ownerOf(UUID accountId) {
        return Caller.customer(accountId.equals(a) ? customerOfA : customerOfB);
    }

    @Test
    void failureBeforeTheTransferIsStoredRestoresBothAccountsAndTheKeyCanBeUsedAgain() {
        assertFailureLeavesNothingBehind(accounts, new ForwardingTransferRepository(transfers) {
            @Override
            public void save(Transfer transfer) {
                throw new IllegalStateException("storage failed");
            }
        });
    }

    @Test
    void failureAfterTheTransferIsStoredRemovesItAgain() {
        assertFailureLeavesNothingBehind(accounts, new ForwardingTransferRepository(transfers) {
            @Override
            public void save(Transfer transfer) {
                super.save(transfer);
                throw new IllegalStateException("storage failed");
            }
        });
    }

    @Test
    void failureOfTheSecondAccountRestoresTheFirst() {
        AtomicInteger saves = new AtomicInteger();
        assertFailureLeavesNothingBehind(new ForwardingAccountRepository(accounts) {
            @Override
            public void save(Account account) {
                if (saves.incrementAndGet() == 2) {
                    throw new IllegalStateException("storage failed");
                }
                super.save(account);
            }
        }, transfers);
    }

    private void assertFailureLeavesNothingBehind(AccountRepository failingAccounts, TransferRepository failingTransfers) {
        assertThatThrownBy(() -> service(failingAccounts, failingTransfers).transfer(ownerOf(a), a, IBAN_B, eur("10.00"), key))
                .hasMessage("storage failed");

        assertThat(balance(a)).isEqualTo(eur("100.00"));
        assertThat(balance(b)).isEqualTo(eur("100.00"));
        assertThat(transfers.findByIdempotencyKey(a, key)).isEmpty();

        service(accounts, transfers).transfer(ownerOf(a), a, IBAN_B, eur("10.00"), key);

        assertThat(balance(a)).isEqualTo(eur("90.00"));
        assertThat(balance(b)).isEqualTo(eur("110.00"));
        assertThat(transfers.findByIdempotencyKey(a, key)).isPresent();
    }

    @Test
    void parallelRequestsWithTheSameKeyMoveTheMoneyOnce() throws Exception {
        TransferService service = service(accounts, transfers);

        List<Transfer> results = inParallel(8, () -> service.transfer(ownerOf(a), a, IBAN_B, eur("10.00"), key));

        assertThat(new HashSet<>(results)).hasSize(1);
        assertThat(balance(a)).isEqualTo(eur("90.00"));
        assertThat(balance(b)).isEqualTo(eur("110.00"));
    }

    /**
     * Every third attempt to store a transfer fails, while others run in both directions. The
     * amounts differ by direction, so the two directions cannot cancel each other out.
     */
    @Test
    void manyParallelTransfersWithFailuresNeitherCreateNorLoseMoney() throws Exception {
        AtomicInteger attempts = new AtomicInteger();
        TransferService service = service(accounts, new ForwardingTransferRepository(transfers) {
            @Override
            public void save(Transfer transfer) {
                super.save(transfer);
                if (attempts.incrementAndGet() % 3 == 0) {
                    throw new IllegalStateException("storage failed");
                }
            }
        });
        AtomicInteger direction = new AtomicInteger();

        List<Integer> centsFromA = inParallel(8, () -> {
            boolean fromA = direction.getAndIncrement() % 2 == 0;
            int cents = fromA ? 2 : 1;
            int moved = 0;
            for (int i = 0; i < 500; i++) {
                try {
                    service.transfer(ownerOf(fromA ? a : b), fromA ? a : b, fromA ? IBAN_B : IBAN_A,
                            eur("0.0" + cents), UUID.randomUUID());
                    moved += cents;
                } catch (IllegalStateException e) {
                    assertThat(e).hasMessage("storage failed");
                }
            }
            return fromA ? moved : -moved;
        });

        BigDecimal net = BigDecimal.valueOf(centsFromA.stream().mapToInt(Integer::intValue).sum(), 2);
        assertThat(balance(a).amount()).isEqualByComparingTo(new BigDecimal("100.00").subtract(net));
        assertThat(balance(b).amount()).isEqualByComparingTo(new BigDecimal("100.00").add(net));
    }

    private TransferService service(AccountRepository accountRepository, TransferRepository transferRepository) {
        return new TransferService(accountRepository, transferRepository, runner, Clock.systemUTC());
    }

    private Money balance(UUID id) {
        return accounts.findById(id).orElseThrow().balance();
    }

    private static Money eur(String amount) {
        return Money.of(new BigDecimal(amount), EUR);
    }

    private static <T> List<T> inParallel(int threads, Callable<T> work) throws Exception {
        try (ExecutorService executor = Executors.newFixedThreadPool(threads)) {
            List<T> results = new ArrayList<>();
            for (Future<T> future : executor.invokeAll(Collections.nCopies(threads, work))) {
                results.add(future.get());
            }
            return results;
        }
    }
}
