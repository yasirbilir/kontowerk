package de.kontower.kontower.account.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.kontower.kontower.account.domain.Account;
import de.kontower.kontower.account.domain.AccountNotActiveException;
import de.kontower.kontower.account.domain.AccountStatus;
import de.kontower.kontower.account.domain.CurrencyMismatchException;
import de.kontower.kontower.account.domain.Deposit;
import de.kontower.kontower.account.domain.Iban;
import de.kontower.kontower.account.domain.LedgerAccount;
import de.kontower.kontower.account.domain.LedgerEntry;
import de.kontower.kontower.account.domain.LedgerTransaction;
import de.kontower.kontower.account.domain.LedgerTransactionType;
import de.kontower.kontower.account.domain.Money;
import de.kontower.kontower.shared.application.Caller;
import de.kontower.kontower.shared.application.ConcurrencyConflictException;
import de.kontower.kontower.support.identity.TestCallers;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Currency;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class DepositServiceTest {

    private static final Currency EUR = Currency.getInstance("EUR");
    private static final Currency USD = Currency.getInstance("USD");
    private static final Instant NOW = Instant.parse("2027-01-02T10:15:30Z");
    private static final UUID KEY = UUID.randomUUID();
    /** Public documentation example IBAN, not a real personal account. */
    private static final Iban IBAN = Iban.of("DE89370400440532013000");

    private final RecordingTransactionRunner transactions = new RecordingTransactionRunner();
    private final FakeAccountRepository repository = new FakeAccountRepository(transactions);
    private final FakeDepositRepository deposits = new FakeDepositRepository(transactions);
    private final FakeLedgerRepository ledger = new FakeLedgerRepository(transactions);
    private final DepositService service =
            new DepositService(repository, deposits, ledger, transactions, Clock.fixed(NOW, ZoneOffset.UTC));

    private static Money eur(String amount) {
        return Money.of(new BigDecimal(amount), EUR);
    }

    /** An account that is already stored, without counting as a save of the use case. */
    private Account storedAccount(String balance) {
        Account account = new Account(UUID.randomUUID(), UUID.randomUUID(), IBAN, eur(balance), AccountStatus.ACTIVE);
        repository.accounts.put(account.id(), account);
        return account;
    }

    // --- successful deposit ---

    @Test
    void returnsTheAccountWithTheIncreasedBalance() {
        Account stored = storedAccount("100.00");

        DepositResult result = service.deposit(TestCallers.employee(), stored.id(), eur("25.50"), KEY);

        assertThat(result.account().id()).isEqualTo(stored.id());
        assertThat(result.account().balance()).isEqualTo(eur("125.50"));
        assertThat(deposits.stored).containsExactly(result.deposit());
        Deposit deposit = result.deposit();
        assertThat(deposit).isEqualTo(new Deposit(
                deposit.id(), stored.id(), eur("25.50"), eur("125.50"), NOW, KEY));
    }

    @Test
    void savesTheAccountOnceWithTheNewBalance() {
        Account stored = storedAccount("100.00");

        service.deposit(TestCallers.employee(), stored.id(), eur("25.50"), KEY);

        assertThat(repository.savedIds).containsExactly(stored.id());
        assertThat(repository.savedBalances).containsExactly(eur("125.50"));
    }

    // --- transaction boundary ---

    @Test
    void readsAndSavesInOneReadWriteTransaction() {
        Account stored = storedAccount("100.00");

        service.deposit(TestCallers.employee(), stored.id(), eur("25.50"), KEY);

        assertThat(transactions.readWriteTransactions).isEqualTo(1);
        assertThat(transactions.readOnlyTransactions).isZero();
        assertThat(repository.callsOutsideTransaction).isZero();
        assertThat(deposits.callsOutsideTransaction).isZero();
    }

    // --- ledger ---

    @Test
    void depositIsPostedToTheLedgerWithTheUserWhoStartedIt() {
        Account stored = storedAccount("100.00");
        Caller employee = TestCallers.employee();

        Deposit deposit = service.deposit(employee, stored.id(), eur("25.50"), KEY).deposit();

        assertThat(ledger.stored).hasSize(1);
        LedgerTransaction posted = ledger.stored.getFirst();
        assertThat(posted).isEqualTo(new LedgerTransaction(posted.id(), LedgerTransactionType.DEPOSIT, null,
                deposit.id(), employee.userId(), NOW, List.of(
                        LedgerEntry.debit(LedgerAccount.COUNTER_CASH, eur("25.50")),
                        LedgerEntry.credit(LedgerAccount.customerDeposits(stored.id()), eur("25.50")))));
        assertThat(ledger.callsOutsideTransaction).isZero();
    }

    /** All three are stored in one transaction, so its failure is the failure of the deposit. */
    @Test
    void failureOfTheLedgerIsPassedOnFromTheSameTransaction() {
        Account stored = storedAccount("100.00");
        IllegalStateException failure = new IllegalStateException("ledger failed");
        ledger.onSave = () -> {
            throw failure;
        };

        assertThatThrownBy(() -> service.deposit(TestCallers.employee(), stored.id(), eur("25.50"), KEY))
                .isSameAs(failure);

        assertThat(transactions.readWriteTransactions).isEqualTo(1);
        assertThat(transactions.readOnlyTransactions).isZero();
    }

    // --- repeated requests ---

    @Test
    void repeatedRequestReturnsTheFirstDepositAndAddsNoMoney() {
        Account stored = storedAccount("100.00");
        Deposit first = service.deposit(TestCallers.employee(), stored.id(), eur("25.50"), KEY).deposit();
        service.deposit(TestCallers.employee(), stored.id(), eur("10.00"), UUID.randomUUID());

        // Also by another employee and with the amount written differently.
        Deposit repeated = service.deposit(TestCallers.employee(), stored.id(), eur("25.5"), KEY).deposit();

        assertThat(repeated).isEqualTo(first);
        assertThat(repeated.balanceAfter()).isEqualTo(eur("125.50"));
        assertThat(stored.balance()).isEqualTo(eur("135.50"));
        assertThat(repository.savedIds).hasSize(2);
        assertThat(deposits.stored).hasSize(2);
        assertThat(ledger.stored).hasSize(2);
    }

    @Test
    void repeatedRequestDoesNotDependOnTheCurrentStatusOfTheAccount() {
        Account stored = storedAccount("100.00");
        Deposit first = service.deposit(TestCallers.employee(), stored.id(), eur("25.50"), KEY).deposit();
        stored.freeze();

        assertThat(service.deposit(TestCallers.employee(), stored.id(), eur("25.50"), KEY).deposit()).isEqualTo(first);
    }

    @Test
    void usedKeyWithOtherAmountOrCurrencyIsRejected() {
        Account stored = storedAccount("100.00");
        service.deposit(TestCallers.employee(), stored.id(), eur("25.50"), KEY);

        for (Money other : List.of(eur("25.51"), Money.of(new BigDecimal("25.50"), USD))) {
            assertThatThrownBy(() -> service.deposit(TestCallers.employee(), stored.id(), other, KEY))
                    .isInstanceOf(IdempotencyKeyReusedException.class)
                    .hasMessage("the idempotency key was already used for a different deposit");
        }
        assertThat(stored.balance()).isEqualTo(eur("125.50"));
        assertThat(deposits.stored).hasSize(1);
        assertThat(ledger.stored).hasSize(1);
    }

    @Test
    void sameKeyForAnotherAccountIsASeparateDeposit() {
        Account stored = storedAccount("100.00");
        Account other = storedAccount("0.00");

        service.deposit(TestCallers.employee(), stored.id(), eur("25.50"), KEY);
        service.deposit(TestCallers.employee(), other.id(), eur("5.00"), KEY);

        assertThat(stored.balance()).isEqualTo(eur("125.50"));
        assertThat(other.balance()).isEqualTo(eur("5.00"));
        assertThat(deposits.stored).hasSize(2);
    }

    // --- conflicts ---

    @Test
    void conflictWithTheSameRequestReturnsItsDepositFromANewReadOnlyTransaction() {
        Account stored = storedAccount("100.00");
        Deposit winner = depositWonByAnotherRequest(stored, "25.50");
        repository.onSave = () -> {
            deposits.stored.add(winner);
            throw new ConcurrencyConflictException(new RuntimeException("stale"));
        };

        assertThat(service.deposit(TestCallers.employee(), stored.id(), eur("25.50"), KEY).deposit()).isEqualTo(winner);

        assertThat(ledger.stored).isEmpty();
        assertThat(transactions.readWriteTransactions).isEqualTo(1);
        assertThat(transactions.readOnlyTransactions).isEqualTo(1);
        assertThat(repository.callsOutsideTransaction).isZero();
        assertThat(deposits.callsOutsideTransaction).isZero();
    }

    @Test
    void conflictWithARequestThatUsedTheKeyForOtherContentIsRejected() {
        Account stored = storedAccount("100.00");
        repository.onSave = () -> {
            deposits.stored.add(depositWonByAnotherRequest(stored, "99.00"));
            throw new ConcurrencyConflictException(new RuntimeException("stale"));
        };

        assertThatThrownBy(() -> service.deposit(TestCallers.employee(), stored.id(), eur("25.50"), KEY))
                .isInstanceOf(IdempotencyKeyReusedException.class);
    }

    @Test
    void conflictWithAnotherChangeIsPassedOn() {
        Account stored = storedAccount("100.00");
        ConcurrencyConflictException conflict = new ConcurrencyConflictException(new RuntimeException("stale"));
        repository.onSave = () -> {
            throw conflict;
        };

        assertThatThrownBy(() -> service.deposit(TestCallers.employee(), stored.id(), eur("25.50"), KEY))
                .isSameAs(conflict);
        assertThat(deposits.stored).isEmpty();
    }

    private static Deposit depositWonByAnotherRequest(Account account, String amount) {
        return new Deposit(UUID.randomUUID(), account.id(), eur(amount), eur("500.00"), NOW, KEY);
    }

    // --- rejected deposits ---

    /** A rejected request must not use up the key, not even for other content. */
    @Test
    void keyOfARejectedDepositCanBeUsedAgain() {
        Account stored = storedAccount("100.00");
        assertThatThrownBy(() -> service.deposit(
                TestCallers.employee(), stored.id(), Money.of(new BigDecimal("10.00"), USD), KEY))
                .isInstanceOf(CurrencyMismatchException.class);
        assertThat(deposits.stored).isEmpty();
        assertThat(ledger.stored).isEmpty();

        service.deposit(TestCallers.employee(), stored.id(), eur("20.00"), KEY);

        assertThat(stored.balance()).isEqualTo(eur("120.00"));
        assertThat(deposits.stored).hasSize(1);
    }

    @Test
    void unknownAccountThrowsAccountNotFoundAndSavesNothing() {
        UUID unknownId = UUID.randomUUID();

        assertThatThrownBy(() -> service.deposit(TestCallers.employee(), unknownId, eur("10.00"), KEY))
                .isInstanceOf(AccountNotFoundException.class)
                .satisfies(e -> assertThat(((AccountNotFoundException) e).accountId()).isEqualTo(unknownId));
        assertThat(repository.savedIds).isEmpty();
    }

    @Test
    void frozenAccountIsRejectedAndNotSaved() {
        Account stored = storedAccount("100.00");
        stored.freeze();

        assertThatThrownBy(() -> service.deposit(TestCallers.employee(), stored.id(), eur("10.00"), KEY))
                .isInstanceOf(AccountNotActiveException.class);
        assertThat(repository.savedIds).isEmpty();
        assertThat(stored.balance()).isEqualTo(eur("100.00"));
    }

    @Test
    void otherCurrencyIsRejectedAndNotSaved() {
        Account stored = storedAccount("100.00");

        assertThatThrownBy(() -> service.deposit(TestCallers.employee(), stored.id(), Money.of(new BigDecimal("10.00"), USD), KEY))
                .isInstanceOf(CurrencyMismatchException.class);
        assertThat(repository.savedIds).isEmpty();
        assertThat(stored.balance()).isEqualTo(eur("100.00"));
    }

    @Test
    void zeroAmountIsRejectedAndNotSaved() {
        Account stored = storedAccount("100.00");

        assertThatThrownBy(() -> service.deposit(TestCallers.employee(), stored.id(), eur("0.00"), KEY))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("positive");
        assertThat(repository.savedIds).isEmpty();
    }

    // --- null handling ---

    @Test
    void nullArgumentsAreRejectedBeforeAnyTransactionStarts() {
        assertThatThrownBy(() -> service.deposit(null, UUID.randomUUID(), eur("10.00"), KEY))
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("caller");
        assertThatThrownBy(() -> service.deposit(TestCallers.employee(), null, eur("10.00"), KEY))
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("accountId");
        assertThatThrownBy(() -> service.deposit(TestCallers.employee(), UUID.randomUUID(), null, KEY))
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("amount");
        assertThatThrownBy(() -> service.deposit(TestCallers.employee(), UUID.randomUUID(), eur("10.00"), null))
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("idempotencyKey");
        assertThat(transactions.readWriteTransactions).isZero();
    }

    @Test
    void rejectsMissingDependencies() {
        assertThatThrownBy(() -> new DepositService(null, deposits, ledger, transactions, Clock.systemUTC()))
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("accountRepository");
        assertThatThrownBy(() -> new DepositService(repository, null, ledger, transactions, Clock.systemUTC()))
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("depositRepository");
        assertThatThrownBy(() -> new DepositService(repository, deposits, null, transactions, Clock.systemUTC()))
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("ledgerRepository");
        assertThatThrownBy(() -> new DepositService(repository, deposits, ledger, null, Clock.systemUTC()))
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("transactionRunner");
        assertThatThrownBy(() -> new DepositService(repository, deposits, ledger, transactions, null))
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("clock");
    }

    /** Records every save and counts calls made while no transaction is active. */
    private static final class FakeAccountRepository implements AccountRepository {
        private final Map<UUID, Account> accounts = new HashMap<>();
        private final List<UUID> savedIds = new ArrayList<>();
        private final List<Money> savedBalances = new ArrayList<>();
        private final RecordingTransactionRunner transactions;
        private int callsOutsideTransaction;
        /** Runs at the start of every save, e.g. to simulate another request. */
        private Runnable onSave = () -> { };

        FakeAccountRepository(RecordingTransactionRunner transactions) {
            this.transactions = transactions;
        }

        private void recordCall() {
            if (!transactions.isActive()) {
                callsOutsideTransaction++;
            }
        }

        @Override
        public void save(Account account) {
            recordCall();
            onSave.run();
            accounts.put(account.id(), account);
            savedIds.add(account.id());
            savedBalances.add(account.balance());
        }

        @Override
        public boolean existsByIban(Iban iban) {
            recordCall();
            return accounts.values().stream().anyMatch(account -> account.iban().equals(iban));
        }

        @Override
        public Optional<Account> findById(UUID id) {
            recordCall();
            return Optional.ofNullable(accounts.get(id));
        }

        @Override
        public Optional<Account> findByIban(Iban iban) {
            recordCall();
            return accounts.values().stream().filter(account -> account.iban().equals(iban)).findFirst();
        }
    }

    private static final class FakeDepositRepository implements DepositRepository {
        private final List<Deposit> stored = new ArrayList<>();
        private final RecordingTransactionRunner transactions;
        private int callsOutsideTransaction;

        FakeDepositRepository(RecordingTransactionRunner transactions) {
            this.transactions = transactions;
        }

        private void recordCall() {
            if (!transactions.isActive()) {
                callsOutsideTransaction++;
            }
        }

        @Override
        public void save(Deposit deposit) {
            recordCall();
            stored.add(deposit);
        }

        @Override
        public Optional<Deposit> findByIdempotencyKey(UUID accountId, UUID idempotencyKey) {
            recordCall();
            return stored.stream().filter(deposit -> deposit.accountId().equals(accountId)
                    && deposit.idempotencyKey().equals(idempotencyKey)).findFirst();
        }
    }

    private static final class FakeLedgerRepository implements LedgerRepository {
        private final List<LedgerTransaction> stored = new ArrayList<>();
        private final RecordingTransactionRunner transactions;
        private int callsOutsideTransaction;
        private Runnable onSave = () -> { };

        FakeLedgerRepository(RecordingTransactionRunner transactions) {
            this.transactions = transactions;
        }

        @Override
        public void save(LedgerTransaction transaction) {
            if (!transactions.isActive()) {
                callsOutsideTransaction++;
            }
            onSave.run();
            stored.add(transaction);
        }

        @Override
        public Optional<LedgerTransaction> findById(UUID id) {
            return stored.stream().filter(transaction -> transaction.id().equals(id)).findFirst();
        }
    }
}
