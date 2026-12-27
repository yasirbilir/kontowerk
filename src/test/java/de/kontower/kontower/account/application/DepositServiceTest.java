package de.kontower.kontower.account.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.kontower.kontower.account.domain.Account;
import de.kontower.kontower.account.domain.AccountNotActiveException;
import de.kontower.kontower.account.domain.AccountStatus;
import de.kontower.kontower.account.domain.CurrencyMismatchException;
import de.kontower.kontower.account.domain.Iban;
import de.kontower.kontower.account.domain.Money;
import java.math.BigDecimal;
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
    /** Public documentation example IBAN, not a real personal account. */
    private static final Iban IBAN = Iban.of("DE89370400440532013000");

    private final RecordingTransactionRunner transactions = new RecordingTransactionRunner();
    private final FakeAccountRepository repository = new FakeAccountRepository(transactions);
    private final DepositService service = new DepositService(repository, transactions);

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

        Account result = service.deposit(stored.id(), eur("25.50"));

        assertThat(result.id()).isEqualTo(stored.id());
        assertThat(result.balance()).isEqualTo(eur("125.50"));
    }

    @Test
    void savesTheAccountOnceWithTheNewBalance() {
        Account stored = storedAccount("100.00");

        service.deposit(stored.id(), eur("25.50"));

        assertThat(repository.savedIds).containsExactly(stored.id());
        assertThat(repository.savedBalances).containsExactly(eur("125.50"));
    }

    // --- transaction boundary ---

    @Test
    void readsAndSavesInOneReadWriteTransaction() {
        Account stored = storedAccount("100.00");

        service.deposit(stored.id(), eur("25.50"));

        assertThat(transactions.readWriteTransactions).isEqualTo(1);
        assertThat(transactions.readOnlyTransactions).isZero();
        assertThat(repository.callsOutsideTransaction).isZero();
    }

    // --- rejected deposits ---

    @Test
    void unknownAccountThrowsAccountNotFoundAndSavesNothing() {
        UUID unknownId = UUID.randomUUID();

        assertThatThrownBy(() -> service.deposit(unknownId, eur("10.00")))
                .isInstanceOf(AccountNotFoundException.class)
                .satisfies(e -> assertThat(((AccountNotFoundException) e).accountId()).isEqualTo(unknownId));
        assertThat(repository.savedIds).isEmpty();
    }

    @Test
    void frozenAccountIsRejectedAndNotSaved() {
        Account stored = storedAccount("100.00");
        stored.freeze();

        assertThatThrownBy(() -> service.deposit(stored.id(), eur("10.00")))
                .isInstanceOf(AccountNotActiveException.class);
        assertThat(repository.savedIds).isEmpty();
        assertThat(stored.balance()).isEqualTo(eur("100.00"));
    }

    @Test
    void otherCurrencyIsRejectedAndNotSaved() {
        Account stored = storedAccount("100.00");

        assertThatThrownBy(() -> service.deposit(stored.id(), Money.of(new BigDecimal("10.00"), USD)))
                .isInstanceOf(CurrencyMismatchException.class);
        assertThat(repository.savedIds).isEmpty();
        assertThat(stored.balance()).isEqualTo(eur("100.00"));
    }

    @Test
    void zeroAmountIsRejectedAndNotSaved() {
        Account stored = storedAccount("100.00");

        assertThatThrownBy(() -> service.deposit(stored.id(), eur("0.00")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("positive");
        assertThat(repository.savedIds).isEmpty();
    }

    // --- null handling ---

    @Test
    void nullArgumentsAreRejectedBeforeAnyTransactionStarts() {
        assertThatThrownBy(() -> service.deposit(null, eur("10.00")))
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("accountId");
        assertThatThrownBy(() -> service.deposit(UUID.randomUUID(), null))
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("amount");
        assertThat(transactions.readWriteTransactions).isZero();
    }

    @Test
    void rejectsMissingDependencies() {
        assertThatThrownBy(() -> new DepositService(null, transactions))
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("accountRepository");
        assertThatThrownBy(() -> new DepositService(repository, null))
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("transactionRunner");
    }

    /** Records every save and counts calls made while no transaction is active. */
    private static final class FakeAccountRepository implements AccountRepository {
        private final Map<UUID, Account> accounts = new HashMap<>();
        private final List<UUID> savedIds = new ArrayList<>();
        private final List<Money> savedBalances = new ArrayList<>();
        private final RecordingTransactionRunner transactions;
        private int callsOutsideTransaction;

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
}
