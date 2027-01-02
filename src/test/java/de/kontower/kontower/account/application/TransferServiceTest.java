package de.kontower.kontower.account.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.kontower.kontower.account.domain.Account;
import de.kontower.kontower.account.domain.AccountNotActiveException;
import de.kontower.kontower.account.domain.AccountStatus;
import de.kontower.kontower.account.domain.Iban;
import de.kontower.kontower.account.domain.InsufficientFundsException;
import de.kontower.kontower.account.domain.LedgerAccount;
import de.kontower.kontower.account.domain.LedgerEntry;
import de.kontower.kontower.account.domain.LedgerTransaction;
import de.kontower.kontower.account.domain.LedgerTransactionType;
import de.kontower.kontower.account.domain.Money;
import de.kontower.kontower.account.domain.SameAccountTransferException;
import de.kontower.kontower.account.domain.TargetAccountUnavailableException;
import de.kontower.kontower.account.domain.Transfer;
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

class TransferServiceTest {

    private static final Currency EUR = Currency.getInstance("EUR");
    private static final Instant NOW = Instant.parse("2026-12-27T10:15:30.123456Z");
    /** Fictional KontoWerk IBANs. */
    private static final Iban SOURCE_IBAN = Iban.of("DE66100200300010000001");
    private static final Iban TARGET_IBAN = Iban.of("DE39100200300010000002");
    private static final Iban UNKNOWN_IBAN = Iban.of("DE89370400440532013000");
    private static final UUID LOWER_ID = UUID.fromString("00000000-0000-0000-0000-000000000001");
    private static final UUID HIGHER_ID = UUID.fromString("00000000-0000-0000-0000-000000000002");

    private final RecordingTransactionRunner transactions = new RecordingTransactionRunner();
    private final FakeAccounts accounts = new FakeAccounts();
    private final FakeTransfers transfers = new FakeTransfers();
    private final FakeLedger ledger = new FakeLedger();
    /** Every repository call in order, for example "save account ...". */
    private final List<String> calls = new ArrayList<>();
    private int callsOutsideTransaction;
    private final TransferService service =
            new TransferService(accounts, transfers, ledger, transactions, Clock.fixed(NOW, ZoneOffset.UTC));

    private final UUID key = UUID.randomUUID();
    private final Account source = stored(LOWER_ID, SOURCE_IBAN, "100.00");
    private final Account target = stored(HIGHER_ID, TARGET_IBAN, "20.00");

    private Account stored(UUID id, Iban iban, String balance) {
        Account account = new Account(id, UUID.randomUUID(), iban, eur(balance), AccountStatus.ACTIVE);
        accounts.byId.put(id, account);
        return account;
    }

    private static Caller ownerOf(Account account) {
        return TestCallers.customer(account.customerId());
    }

    private static Money eur(String amount) {
        return Money.of(new BigDecimal(amount), EUR);
    }

    // --- successful transfer ---

    @Test
    void movesTheMoneyAndReturnsTheStoredTransfer() {
        Transfer result = service.transfer(ownerOf(source), source.id(), TARGET_IBAN, eur("30.00"), key);

        assertThat(source.balance()).isEqualTo(eur("70.00"));
        assertThat(target.balance()).isEqualTo(eur("50.00"));
        assertThat(transfers.stored).containsExactly(result);
        assertThat(result).isEqualTo(new Transfer(result.id(), source.id(), SOURCE_IBAN, target.id(), TARGET_IBAN,
                eur("30.00"), NOW, key));
    }

    @Test
    void doesEverythingInOneReadWriteTransaction() {
        service.transfer(ownerOf(source), source.id(), TARGET_IBAN, eur("30.00"), key);

        assertThat(transactions.readWriteTransactions).isEqualTo(1);
        assertThat(transactions.readOnlyTransactions).isZero();
        assertThat(callsOutsideTransaction).isZero();
    }

    /** The fixed order prevents deadlocks, so it must not depend on the direction of the transfer. */
    @Test
    void savesTheLowerIdFirstInBothDirectionsAndTheLedgerLast() {
        List<String> expected = List.of(
                "save account " + LOWER_ID, "save account " + HIGHER_ID, "save transfer", "save ledger");

        service.transfer(ownerOf(source), LOWER_ID, TARGET_IBAN, eur("10.00"), key);
        assertThat(saves()).isEqualTo(expected);

        calls.clear();
        service.transfer(ownerOf(target), HIGHER_ID, SOURCE_IBAN, eur("10.00"), key);
        assertThat(saves()).isEqualTo(expected);
    }

    /**
     * If the key were looked up first, a repeated request could miss the first transfer and then
     * read the already reduced balance: a wrong "insufficient funds" instead of the first result.
     */
    @Test
    void readsTheSourceAccountBeforeLookingUpTheKey() {
        service.transfer(ownerOf(source), source.id(), TARGET_IBAN, eur("10.00"), key);

        assertThat(calls).startsWith("find account " + source.id(), "find transfer");
    }

    // --- ledger ---

    @Test
    void transferIsPostedToTheLedgerWithTheUserWhoStartedIt() {
        Caller owner = ownerOf(source);

        Transfer transfer = service.transfer(owner, source.id(), TARGET_IBAN, eur("30.00"), key);

        assertThat(ledger.stored).hasSize(1);
        LedgerTransaction posted = ledger.stored.getFirst();
        assertThat(posted).isEqualTo(new LedgerTransaction(posted.id(), LedgerTransactionType.TRANSFER, transfer.id(),
                null, owner.userId(), NOW, List.of(
                        LedgerEntry.debit(LedgerAccount.customerDeposits(source.id()), eur("30.00")),
                        LedgerEntry.credit(LedgerAccount.customerDeposits(target.id()), eur("30.00")))));
    }

    /** Everything is stored in one transaction, so a failure of the ledger is a failure of the transfer. */
    @Test
    void failureOfTheLedgerIsPassedOnFromTheSameTransaction() {
        IllegalStateException failure = new IllegalStateException("ledger failed");
        ledger.onSave = () -> {
            throw failure;
        };

        assertThatThrownBy(() -> service.transfer(ownerOf(source), source.id(), TARGET_IBAN, eur("30.00"), key))
                .isSameAs(failure);

        assertThat(transactions.readWriteTransactions).isEqualTo(1);
        assertThat(transactions.readOnlyTransactions).isZero();
    }

    // --- rejected transfers ---

    @Test
    void unknownSourceAccountIsNotFound() {
        UUID unknown = UUID.randomUUID();

        assertThatThrownBy(() -> service.transfer(ownerOf(source), unknown, TARGET_IBAN, eur("10.00"), key))
                .isInstanceOfSatisfying(AccountNotFoundException.class,
                        e -> assertThat(e.accountId()).isEqualTo(unknown));
        assertThat(saves()).isEmpty();
    }

    /** The same answer as for an unknown account, also for an employee. */
    @Test
    void onlyTheOwnerCanTransfer() {
        for (Caller other : List.of(ownerOf(target), TestCallers.employee())) {
            assertThatThrownBy(() -> service.transfer(other, source.id(), TARGET_IBAN, eur("10.00"), key))
                    .isInstanceOf(AccountNotFoundException.class);
        }
        assertThat(saves()).isEmpty();
    }

    /** Somebody who learned a key must not get the transfer that was made with it. */
    @Test
    void earlierTransferIsNotRevealedToAnotherCustomer() {
        service.transfer(ownerOf(source), source.id(), TARGET_IBAN, eur("30.00"), key);
        calls.clear();

        assertThatThrownBy(() -> service.transfer(ownerOf(target), source.id(), TARGET_IBAN, eur("30.00"), key))
                .isInstanceOf(AccountNotFoundException.class);

        assertThat(calls).containsExactly("find account " + source.id());
    }

    @Test
    void unknownAndUnusableTargetsCannotBeToldApart() {
        String message = "the target account cannot receive this transfer";

        assertRejected(UNKNOWN_IBAN, "10.00", TargetAccountUnavailableException.class, message);
        target.freeze();
        assertRejected(TARGET_IBAN, "10.00", TargetAccountUnavailableException.class, message);
    }

    /** Otherwise a huge amount would reveal for free whether an IBAN exists. */
    @Test
    void problemsOfTheSourceAreReportedTheSameWhetherOrNotTheTargetExists() {
        assertRejected(TARGET_IBAN, "100.01", InsufficientFundsException.class, "insufficient funds");
        assertRejected(UNKNOWN_IBAN, "100.01", InsufficientFundsException.class, "insufficient funds");

        source.freeze();
        assertRejected(TARGET_IBAN, "10.00", AccountNotActiveException.class, "cannot transfer: account is FROZEN");
        assertRejected(UNKNOWN_IBAN, "10.00", AccountNotActiveException.class, "cannot transfer: account is FROZEN");
    }

    @Test
    void transferToTheOwnIbanIsRejected() {
        assertRejected(SOURCE_IBAN, "10.00", SameAccountTransferException.class,
                "source and target account must be different");
    }

    private void assertRejected(Iban targetIban, String amount, Class<? extends Exception> type, String message) {
        assertThatThrownBy(() -> service.transfer(ownerOf(source), source.id(), targetIban, eur(amount), key))
                .isExactlyInstanceOf(type)
                .hasMessage(message);
        assertThat(source.balance()).isEqualTo(eur("100.00"));
        assertThat(target.balance()).isEqualTo(eur("20.00"));
        assertThat(saves()).isEmpty();
    }

    // --- repeated requests ---

    @Test
    void repeatedRequestReturnsTheFirstTransferAndMovesNoMoney() {
        Transfer first = service.transfer(ownerOf(source), source.id(), TARGET_IBAN, eur("30.00"), key);
        calls.clear();

        Transfer repeated = service.transfer(ownerOf(source), source.id(), TARGET_IBAN, eur("30"), key);

        assertThat(repeated).isEqualTo(first);
        assertThat(source.balance()).isEqualTo(eur("70.00"));
        assertThat(target.balance()).isEqualTo(eur("50.00"));
        assertThat(saves()).isEmpty();
    }

    @Test
    void repeatedRequestDoesNotDependOnTheStatusOfTheSourceAccount() {
        Transfer first = service.transfer(ownerOf(source), source.id(), TARGET_IBAN, eur("100.00"), key);

        source.close();
        assertThat(service.transfer(ownerOf(source), source.id(), TARGET_IBAN, eur("100.00"), key)).isEqualTo(first);

        // Without the account nobody can be recognized as its owner. The application never deletes accounts.
        accounts.byId.remove(source.id());
        assertThatThrownBy(() -> service.transfer(ownerOf(source), source.id(), TARGET_IBAN, eur("100.00"), key))
                .isInstanceOf(AccountNotFoundException.class);
    }

    @Test
    void usedKeyWithOtherContentIsRejected() {
        service.transfer(ownerOf(source), source.id(), TARGET_IBAN, eur("30.00"), key);
        calls.clear();

        assertThatThrownBy(() -> service.transfer(ownerOf(source), source.id(), TARGET_IBAN, eur("30.01"), key))
                .isInstanceOf(IdempotencyKeyReusedException.class)
                .hasMessage("the idempotency key was already used for a different transfer");
        assertThatThrownBy(() -> service.transfer(ownerOf(source), source.id(), UNKNOWN_IBAN, eur("30.00"), key))
                .isInstanceOf(IdempotencyKeyReusedException.class);
        assertThat(source.balance()).isEqualTo(eur("70.00"));
        assertThat(saves()).isEmpty();
    }

    @Test
    void sameKeyOfAnotherSourceAccountIsASeparateTransfer() {
        Transfer first = service.transfer(ownerOf(source), source.id(), TARGET_IBAN, eur("30.00"), key);

        Transfer other = service.transfer(ownerOf(target), target.id(), SOURCE_IBAN, eur("30.00"), key);

        assertThat(other.id()).isNotEqualTo(first.id());
        assertThat(other.sourceAccountId()).isEqualTo(target.id());
        assertThat(source.balance()).isEqualTo(eur("100.00"));
    }

    // --- conflicts ---

    @Test
    void conflictWithTheSameRequestReturnsItsTransferFromANewReadOnlyTransaction() {
        Transfer winner = transferWonByAnotherRequest("30.00");
        accounts.onSave = () -> {
            transfers.stored.add(winner);
            throw new ConcurrencyConflictException(new RuntimeException("stale"));
        };

        assertThat(service.transfer(ownerOf(source), source.id(), TARGET_IBAN, eur("30.00"), key)).isEqualTo(winner);
        assertThat(ledger.stored).isEmpty();

        assertThat(transactions.readWriteTransactions).isEqualTo(1);
        assertThat(transactions.readOnlyTransactions).isEqualTo(1);
        assertThat(callsOutsideTransaction).isZero();
    }

    @Test
    void conflictWithARequestThatUsedTheKeyForOtherContentIsRejected() {
        accounts.onSave = () -> {
            transfers.stored.add(transferWonByAnotherRequest("99.00"));
            throw new ConcurrencyConflictException(new RuntimeException("stale"));
        };

        assertThatThrownBy(() -> service.transfer(ownerOf(source), source.id(), TARGET_IBAN, eur("30.00"), key))
                .isInstanceOf(IdempotencyKeyReusedException.class);
    }

    @Test
    void conflictWithAnotherChangeIsPassedOn() {
        ConcurrencyConflictException conflict = new ConcurrencyConflictException(new RuntimeException("stale"));
        accounts.onSave = () -> {
            throw conflict;
        };

        assertThatThrownBy(() -> service.transfer(ownerOf(source), source.id(), TARGET_IBAN, eur("30.00"), key)).isSameAs(conflict);
        assertThat(transfers.stored).isEmpty();
    }

    private Transfer transferWonByAnotherRequest(String amount) {
        return new Transfer(UUID.randomUUID(), source.id(), SOURCE_IBAN, target.id(), TARGET_IBAN,
                eur(amount), NOW, key);
    }

    @Test
    void rejectsNullArguments() {
        assertNullRejected("caller", () -> service.transfer(null, source.id(), TARGET_IBAN, eur("1.00"), key));
        assertNullRejected("sourceAccountId", () -> service.transfer(ownerOf(source), null, TARGET_IBAN, eur("1.00"), key));
        assertNullRejected("targetIban", () -> service.transfer(ownerOf(source), source.id(), null, eur("1.00"), key));
        assertNullRejected("amount", () -> service.transfer(ownerOf(source), source.id(), TARGET_IBAN, null, key));
        assertNullRejected("idempotencyKey", () -> service.transfer(ownerOf(source), source.id(), TARGET_IBAN, eur("1.00"), null));
        assertThat(transactions.readWriteTransactions).isZero();
    }

    @Test
    void rejectsMissingDependencies() {
        Clock clock = Clock.systemUTC();
        assertNullRejected("accountRepository", () -> new TransferService(null, transfers, ledger, transactions, clock));
        assertNullRejected("transferRepository", () -> new TransferService(accounts, null, ledger, transactions, clock));
        assertNullRejected("ledgerRepository", () -> new TransferService(accounts, transfers, null, transactions, clock));
        assertNullRejected("transactionRunner", () -> new TransferService(accounts, transfers, ledger, null, clock));
        assertNullRejected("clock", () -> new TransferService(accounts, transfers, ledger, transactions, null));
    }

    private static void assertNullRejected(String name, Runnable call) {
        assertThatThrownBy(call::run).isInstanceOf(NullPointerException.class).hasMessage(name + " must not be null");
    }

    // --- fakes ---

    private List<String> saves() {
        return calls.stream().filter(call -> call.startsWith("save")).toList();
    }

    private void record(String call) {
        calls.add(call);
        if (!transactions.isActive()) {
            callsOutsideTransaction++;
        }
    }

    private final class FakeAccounts implements AccountRepository {
        private final Map<UUID, Account> byId = new HashMap<>();
        private Runnable onSave = () -> { };

        @Override
        public void save(Account account) {
            record("save account " + account.id());
            onSave.run();
            byId.put(account.id(), account);
        }

        @Override
        public boolean existsByIban(Iban iban) {
            return findByIban(iban).isPresent();
        }

        @Override
        public Optional<Account> findById(UUID id) {
            record("find account " + id);
            return Optional.ofNullable(byId.get(id));
        }

        @Override
        public Optional<Account> findByIban(Iban iban) {
            record("find account " + iban.value());
            return byId.values().stream().filter(account -> account.iban().equals(iban)).findFirst();
        }
    }

    private final class FakeTransfers implements TransferRepository {
        private final List<Transfer> stored = new ArrayList<>();

        @Override
        public void save(Transfer transfer) {
            record("save transfer");
            stored.add(transfer);
        }

        @Override
        public Optional<Transfer> findByIdempotencyKey(UUID sourceAccountId, UUID idempotencyKey) {
            record("find transfer");
            return stored.stream()
                    .filter(transfer -> transfer.sourceAccountId().equals(sourceAccountId)
                            && transfer.idempotencyKey().equals(idempotencyKey))
                    .findFirst();
        }

        @Override
        public List<Transfer> findByAccountId(UUID accountId, int page, int size) {
            throw new UnsupportedOperationException();
        }
    }

    private final class FakeLedger implements LedgerRepository {
        private final List<LedgerTransaction> stored = new ArrayList<>();
        private Runnable onSave = () -> { };

        @Override
        public void save(LedgerTransaction transaction) {
            record("save ledger");
            onSave.run();
            stored.add(transaction);
        }

        @Override
        public Optional<LedgerTransaction> findById(UUID id) {
            throw new UnsupportedOperationException();
        }
    }
}
