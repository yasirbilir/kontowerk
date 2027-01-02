package de.kontower.kontower.account.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.kontower.kontower.account.domain.Account;
import de.kontower.kontower.account.domain.AccountStatus;
import de.kontower.kontower.account.domain.Iban;
import de.kontower.kontower.account.domain.Money;
import de.kontower.kontower.account.domain.Transfer;
import de.kontower.kontower.support.identity.TestCallers;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Currency;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class GetTransferHistoryServiceTest {

    private static final Iban IBAN = Iban.of("DE66100200300010000001");
    private static final Money TEN_EUROS = Money.of(BigDecimal.TEN, Currency.getInstance("EUR"));

    private final RecordingTransactionRunner transactions = new RecordingTransactionRunner();
    private final Account account =
            new Account(UUID.randomUUID(), UUID.randomUUID(), IBAN, TEN_EUROS, AccountStatus.ACTIVE);
    private final List<Transfer> stored = List.of(new Transfer(UUID.randomUUID(), account.id(), IBAN,
            UUID.randomUUID(), Iban.of("DE39100200300010000002"), TEN_EUROS, Instant.now(), UUID.randomUUID()));
    private final List<String> calls = new ArrayList<>();
    private final GetTransferHistoryService service =
            new GetTransferHistoryService(new OneAccount(), new OneHistory(), transactions);

    @Test
    void ownerSeesTheHistoryAndAnotherCustomerGetsNotFound() {
        assertThat(service.getHistory(TestCallers.customer(account.customerId()), account.id(), 0, 20)).isEqualTo(stored);
        calls.clear();

        assertThatThrownBy(() -> service.getHistory(TestCallers.customer(UUID.randomUUID()), account.id(), 0, 20))
                .isInstanceOf(AccountNotFoundException.class);
        assertThat(calls).containsExactly("account, in transaction: true");
    }

    @Test
    void returnsTheRequestedPageInOneReadOnlyTransaction() {
        assertThat(service.getHistory(TestCallers.employee(), account.id(), 2, 50)).isEqualTo(stored);

        assertThat(calls).containsExactly("account, in transaction: true", "page 2, size 50, in transaction: true");
        assertThat(transactions.readOnlyTransactions).isEqualTo(1);
        assertThat(transactions.readWriteTransactions).isZero();
    }

    @Test
    void unknownAccountIsNotFound() {
        UUID unknown = UUID.randomUUID();

        assertThatThrownBy(() -> service.getHistory(TestCallers.employee(), unknown, 0, 20))
                .isInstanceOfSatisfying(AccountNotFoundException.class,
                        e -> assertThat(e.accountId()).isEqualTo(unknown));
    }

    @Test
    void rejectsNullAccountId() {
        assertThatThrownBy(() -> service.getHistory(TestCallers.employee(), null, 0, 20))
                .isInstanceOf(NullPointerException.class)
                .hasMessage("accountId must not be null");
    }

    private final class OneAccount implements AccountRepository {
        @Override
        public Optional<Account> findById(UUID id) {
            calls.add("account, in transaction: " + transactions.isActive());
            return Optional.of(account).filter(found -> found.id().equals(id));
        }

        @Override
        public Optional<Account> findByIban(Iban iban) {
            throw new UnsupportedOperationException();
        }

        @Override
        public boolean existsByIban(Iban iban) {
            throw new UnsupportedOperationException();
        }

        @Override
        public void save(Account account) {
            throw new UnsupportedOperationException();
        }
    }

    private final class OneHistory implements TransferRepository {
        @Override
        public List<Transfer> findByAccountId(UUID accountId, int page, int size) {
            calls.add("page " + page + ", size " + size + ", in transaction: " + transactions.isActive());
            return stored;
        }

        @Override
        public Optional<Transfer> findByIdempotencyKey(UUID sourceAccountId, UUID idempotencyKey) {
            throw new UnsupportedOperationException();
        }

        @Override
        public void save(Transfer transfer) {
            throw new UnsupportedOperationException();
        }
    }
}
