package de.kontower.kontower.account.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.kontower.kontower.account.domain.Account;
import de.kontower.kontower.account.domain.AccountNotActiveException;
import de.kontower.kontower.account.domain.AccountStatus;
import de.kontower.kontower.account.domain.Iban;
import de.kontower.kontower.account.domain.InsufficientFundsException;
import de.kontower.kontower.account.domain.Money;
import de.kontower.kontower.account.domain.SameAccountTransferException;
import de.kontower.kontower.account.domain.TargetAccountUnavailableException;
import de.kontower.kontower.account.domain.Transfer;
import de.kontower.kontower.shared.application.ConcurrencyConflictException;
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
    /** Every repository call in order, for example "save account ...". */
    private final List<String> calls = new ArrayList<>();
    private int callsOutsideTransaction;
    private final TransferService service =
            new TransferService(accounts, transfers, transactions, Clock.fixed(NOW, ZoneOffset.UTC));

    private final UUID key = UUID.randomUUID();
    private final Account source = stored(LOWER_ID, SOURCE_IBAN, "100.00");
    private final Account target = stored(HIGHER_ID, TARGET_IBAN, "20.00");

    private Account stored(UUID id, Iban iban, String balance) {
        Account account = new Account(id, UUID.randomUUID(), iban, eur(balance), AccountStatus.ACTIVE);
        accounts.byId.put(id, account);
        return account;
    }

    private static Money eur(String amount) {
        return Money.of(new BigDecimal(amount), EUR);
    }

    // --- successful transfer ---

    @Test
    void movesTheMoneyAndReturnsTheStoredTransfer() {
        Transfer result = service.transfer(source.id(), TARGET_IBAN, eur("30.00"), key);

        assertThat(source.balance()).isEqualTo(eur("70.00"));
        assertThat(target.balance()).isEqualTo(eur("50.00"));
        assertThat(transfers.stored).containsExactly(result);
        assertThat(result).isEqualTo(new Transfer(result.id(), source.id(), SOURCE_IBAN, target.id(), TARGET_IBAN,
                eur("30.00"), NOW, key));
    }

    @Test
    void doesEverythingInOneReadWriteTransaction() {
        service.transfer(source.id(), TARGET_IBAN, eur("30.00"), key);

        assertThat(transactions.readWriteTransactions).isEqualTo(1);
        assertThat(transactions.readOnlyTransactions).isZero();
        assertThat(callsOutsideTransaction).isZero();
    }

    /** The fixed order prevents deadlocks, so it must not depend on the direction of the transfer. */
    @Test
    void savesTheLowerIdFirstInBothDirectionsAndTheTransferLast() {
        List<String> expected = List.of("save account " + LOWER_ID, "save account " + HIGHER_ID, "save transfer");

        service.transfer(LOWER_ID, TARGET_IBAN, eur("10.00"), key);
        assertThat(saves()).isEqualTo(expected);

        calls.clear();
        service.transfer(HIGHER_ID, SOURCE_IBAN, eur("10.00"), key);
        assertThat(saves()).isEqualTo(expected);
    }

    /**
     * If the key were looked up first, a repeated request could miss the first transfer and then
     * read the already reduced balance: a wrong "insufficient funds" instead of the first result.
     */
    @Test
    void readsTheSourceAccountBeforeLookingUpTheKey() {
        service.transfer(source.id(), TARGET_IBAN, eur("10.00"), key);

        assertThat(calls).startsWith("find account " + source.id(), "find transfer");
    }

    // --- rejected transfers ---

    @Test
    void unknownSourceAccountIsNotFound() {
        UUID unknown = UUID.randomUUID();

        assertThatThrownBy(() -> service.transfer(unknown, TARGET_IBAN, eur("10.00"), key))
                .isInstanceOfSatisfying(AccountNotFoundException.class,
                        e -> assertThat(e.accountId()).isEqualTo(unknown));
        assertThat(saves()).isEmpty();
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
        assertThatThrownBy(() -> service.transfer(source.id(), targetIban, eur(amount), key))
                .isExactlyInstanceOf(type)
                .hasMessage(message);
        assertThat(source.balance()).isEqualTo(eur("100.00"));
        assertThat(target.balance()).isEqualTo(eur("20.00"));
        assertThat(saves()).isEmpty();
    }

    // --- repeated requests ---

    @Test
    void repeatedRequestReturnsTheFirstTransferAndMovesNoMoney() {
        Transfer first = service.transfer(source.id(), TARGET_IBAN, eur("30.00"), key);
        calls.clear();

        Transfer repeated = service.transfer(source.id(), TARGET_IBAN, eur("30"), key);

        assertThat(repeated).isEqualTo(first);
        assertThat(source.balance()).isEqualTo(eur("70.00"));
        assertThat(target.balance()).isEqualTo(eur("50.00"));
        assertThat(saves()).isEmpty();
    }

    @Test
    void repeatedRequestDoesNotDependOnTheCurrentStateOfTheSourceAccount() {
        Transfer first = service.transfer(source.id(), TARGET_IBAN, eur("100.00"), key);

        source.close();
        assertThat(service.transfer(source.id(), TARGET_IBAN, eur("100.00"), key)).isEqualTo(first);

        accounts.byId.remove(source.id());
        assertThat(service.transfer(source.id(), TARGET_IBAN, eur("100.00"), key)).isEqualTo(first);
    }

    @Test
    void usedKeyWithOtherContentIsRejected() {
        service.transfer(source.id(), TARGET_IBAN, eur("30.00"), key);
        calls.clear();

        assertThatThrownBy(() -> service.transfer(source.id(), TARGET_IBAN, eur("30.01"), key))
                .isInstanceOf(IdempotencyKeyReusedException.class)
                .hasMessage("the idempotency key was already used for a different transfer");
        assertThatThrownBy(() -> service.transfer(source.id(), UNKNOWN_IBAN, eur("30.00"), key))
                .isInstanceOf(IdempotencyKeyReusedException.class);
        assertThat(source.balance()).isEqualTo(eur("70.00"));
        assertThat(saves()).isEmpty();
    }

    @Test
    void sameKeyOfAnotherSourceAccountIsASeparateTransfer() {
        Transfer first = service.transfer(source.id(), TARGET_IBAN, eur("30.00"), key);

        Transfer other = service.transfer(target.id(), SOURCE_IBAN, eur("30.00"), key);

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

        assertThat(service.transfer(source.id(), TARGET_IBAN, eur("30.00"), key)).isEqualTo(winner);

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

        assertThatThrownBy(() -> service.transfer(source.id(), TARGET_IBAN, eur("30.00"), key))
                .isInstanceOf(IdempotencyKeyReusedException.class);
    }

    @Test
    void conflictWithAnotherChangeIsPassedOn() {
        ConcurrencyConflictException conflict = new ConcurrencyConflictException(new RuntimeException("stale"));
        accounts.onSave = () -> {
            throw conflict;
        };

        assertThatThrownBy(() -> service.transfer(source.id(), TARGET_IBAN, eur("30.00"), key)).isSameAs(conflict);
        assertThat(transfers.stored).isEmpty();
    }

    private Transfer transferWonByAnotherRequest(String amount) {
        return new Transfer(UUID.randomUUID(), source.id(), SOURCE_IBAN, target.id(), TARGET_IBAN,
                eur(amount), NOW, key);
    }

    @Test
    void rejectsNullArguments() {
        assertNullRejected("sourceAccountId", () -> service.transfer(null, TARGET_IBAN, eur("1.00"), key));
        assertNullRejected("targetIban", () -> service.transfer(source.id(), null, eur("1.00"), key));
        assertNullRejected("amount", () -> service.transfer(source.id(), TARGET_IBAN, null, key));
        assertNullRejected("idempotencyKey", () -> service.transfer(source.id(), TARGET_IBAN, eur("1.00"), null));
        assertThat(transactions.readWriteTransactions).isZero();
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
}
