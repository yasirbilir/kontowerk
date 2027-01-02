package de.kontower.kontower.account.infrastructure.persistence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.kontower.kontower.account.application.DepositRepository;
import de.kontower.kontower.account.application.LedgerRepository;
import de.kontower.kontower.account.application.OpenAccountService;
import de.kontower.kontower.account.application.TransferRepository;
import de.kontower.kontower.account.domain.Account;
import de.kontower.kontower.account.domain.Deposit;
import de.kontower.kontower.account.domain.LedgerAccount;
import de.kontower.kontower.account.domain.LedgerEntry;
import de.kontower.kontower.account.domain.LedgerTransaction;
import de.kontower.kontower.account.domain.LedgerTransactionType;
import de.kontower.kontower.account.domain.Money;
import de.kontower.kontower.account.domain.Transfer;
import de.kontower.kontower.customer.application.CreateCustomerService;
import de.kontower.kontower.shared.application.TransactionRunner;
import de.kontower.kontower.support.customer.TestCustomers;
import de.kontower.kontower.support.identity.TestCallers;
import de.kontower.kontower.support.postgres.PostgresIntegrationTest;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.Currency;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.simple.JdbcClient;

/**
 * {@link JpaLedgerRepositoryAdapter} and the rules of the ledger tables against PostgreSQL in Docker.
 * The domain model cannot create invalid transactions, so the database rules are tested with direct SQL.
 * Ledger rows cannot be deleted; every test uses its own accounts and ids.
 */
@PostgresIntegrationTest
class JpaLedgerRepositoryAdapterPostgresTest {

    private static final UUID USER_ID = UUID.randomUUID();

    @Autowired
    private LedgerRepository repository;
    @Autowired
    private TransferRepository transferRepository;
    @Autowired
    private DepositRepository depositRepository;
    @Autowired
    private OpenAccountService openAccountService;
    @Autowired
    private CreateCustomerService createCustomerService;
    @Autowired
    private TransactionRunner transactionRunner;
    @Autowired
    private JdbcClient jdbc;

    private final UUID id = UUID.randomUUID();
    private Account a;
    private Account b;

    @BeforeEach
    void openAccounts() {
        a = openAccount();
        b = openAccount();
    }

    private Account openAccount() {
        return openAccountService.openAccount(
                TestCallers.employee(), TestCustomers.newCustomer(createCustomerService));
    }

    private static Money eur(String amount) {
        return Money.of(new BigDecimal(amount), Currency.getInstance("EUR"));
    }

    private Transfer storedTransfer() {
        Transfer transfer = new Transfer(UUID.randomUUID(), a.id(), a.iban(), b.id(), b.iban(), eur("25.50"),
                Instant.now(), UUID.randomUUID());
        transferRepository.save(transfer);
        return transfer;
    }

    private Deposit storedDeposit() {
        Deposit deposit = new Deposit(
                UUID.randomUUID(), a.id(), eur("25.50"), eur("125.50"), Instant.now(), UUID.randomUUID());
        depositRepository.save(deposit);
        return deposit;
    }

    // --- save and read again ---

    @Test
    void savedTransferIsReadBackUnchanged() {
        assertReadBackUnchanged(LedgerTransaction.transfer(id, storedTransfer(), USER_ID));
    }

    @Test
    void savedDepositIsReadBackUnchanged() {
        assertReadBackUnchanged(LedgerTransaction.deposit(id, storedDeposit(), USER_ID));
    }

    @Test
    void savedOpeningBalanceIsReadBackUnchanged() {
        assertReadBackUnchanged(LedgerTransaction.openingBalance(id, a.id(), eur("125.50"), Instant.now()));
    }

    private void assertReadBackUnchanged(LedgerTransaction transaction) {
        repository.save(transaction);

        assertThat(repository.findById(id)).contains(transaction);
    }

    /** Two entries are equal and the order is neither by amount nor by direction. */
    @Test
    void manyEntriesKeepTheirValuesAndTheirOrder() {
        LedgerEntry credit = LedgerEntry.credit(LedgerAccount.customerDeposits(b.id()), eur("3.00"));
        LedgerTransaction transaction = new LedgerTransaction(id, LedgerTransactionType.OPENING_BALANCE, null, null,
                null, Instant.now(), List.of(credit,
                        LedgerEntry.debit(LedgerAccount.customerDeposits(a.id()), eur("9.99")),
                        credit,
                        LedgerEntry.debit(LedgerAccount.OPENING_BALANCE, eur("0.01")),
                        LedgerEntry.credit(LedgerAccount.COUNTER_CASH, eur("4.00"))));

        assertReadBackUnchanged(transaction);

        assertThat(jdbc.sql("""
                        SELECT line_no || ' ' || ledger_account || ' ' || direction || ' ' || amount
                        FROM ledger_entry WHERE transaction_id = ? ORDER BY line_no""")
                .param(id).query(String.class).list()).containsExactly(
                        "1 CUSTOMER_DEPOSITS CREDIT 3.00", "2 CUSTOMER_DEPOSITS DEBIT 9.99",
                        "3 CUSTOMER_DEPOSITS CREDIT 3.00", "4 OPENING_BALANCE DEBIT 0.01",
                        "5 COUNTER_CASH CREDIT 4.00");
        assertThat(jdbc.sql("SELECT entry_count FROM ledger_transaction WHERE id = ?").param(id)
                .query(Integer.class).single()).isEqualTo(5);
    }

    @Test
    void unknownIdIsNotFound() {
        assertThat(repository.findById(id)).isEmpty();
    }

    @Test
    void savedTransactionDisappearsIfTheSurroundingTransactionFails() {
        LedgerTransaction transaction = LedgerTransaction.deposit(id, storedDeposit(), USER_ID);

        assertThatThrownBy(() -> transactionRunner.inTransaction(() -> {
            repository.save(transaction);
            assertThat(storedRows()).isEqualTo(3);
            throw new IllegalStateException("later step failed");
        })).hasMessage("later step failed");

        assertThat(storedRows()).isZero();
        repository.save(transaction);
        assertThat(repository.findById(id)).contains(transaction);
    }

    @Test
    void nullArgumentsAreRejected() {
        assertThatThrownBy(() -> repository.save(null))
                .isInstanceOf(NullPointerException.class).hasMessage("transaction must not be null");
        assertThatThrownBy(() -> repository.findById(null))
                .isInstanceOf(NullPointerException.class).hasMessage("id must not be null");
    }

    // --- unique and foreign keys ---

    @Test
    void transferCanBePostedOnlyOnce() {
        Transfer transfer = storedTransfer();
        repository.save(LedgerTransaction.transfer(UUID.randomUUID(), transfer, USER_ID));

        assertViolation("uk_ledger_transaction_transfer",
                () -> repository.save(LedgerTransaction.transfer(id, transfer, USER_ID)));
        assertThat(storedRows()).isZero();
    }

    @Test
    void depositCanBePostedOnlyOnce() {
        Deposit deposit = storedDeposit();
        repository.save(LedgerTransaction.deposit(UUID.randomUUID(), deposit, USER_ID));

        assertViolation("uk_ledger_transaction_deposit",
                () -> repository.save(LedgerTransaction.deposit(id, deposit, USER_ID)));
        assertThat(storedRows()).isZero();
    }

    @Test
    void savingTheSameIdAgainDoesNotOverwriteTheTransaction() {
        LedgerTransaction first = LedgerTransaction.openingBalance(id, a.id(), eur("10.00"), Instant.now());
        repository.save(first);

        assertViolation("pk_ledger_transaction", () -> repository.save(
                LedgerTransaction.openingBalance(id, b.id(), eur("999.00"), Instant.now())));

        assertThat(repository.findById(id)).contains(first);
    }

    @Test
    void referencedRowsMustExist() {
        assertViolation("fk_ledger_transaction_transfer",
                () -> insertTransaction("TRANSFER", UUID.randomUUID(), null, USER_ID, 2));
        assertViolation("fk_ledger_transaction_deposit",
                () -> insertTransaction("DEPOSIT", null, UUID.randomUUID(), USER_ID, 2));
        assertViolation("fk_ledger_entry_transaction",
                () -> insertEntry(1, "COUNTER_CASH", null, "DEBIT", "1.00", "EUR"));
        assertViolation("fk_ledger_entry_account", () -> repository.save(
                LedgerTransaction.openingBalance(id, UUID.randomUUID(), eur("1.00"), Instant.now())));
    }

    // --- CHECK constraints ---

    @Test
    void typeMustMatchTheReferences() {
        UUID transferId = storedTransfer().id();
        UUID depositId = storedDeposit().id();

        assertViolation("ck_ledger_transaction_transfer",
                () -> insertTransaction("TRANSFER", null, null, USER_ID, 2));
        assertViolation("ck_ledger_transaction_deposit",
                () -> insertTransaction("TRANSFER", transferId, depositId, USER_ID, 2));
        assertViolation("ck_ledger_transaction_deposit",
                () -> insertTransaction("DEPOSIT", null, null, USER_ID, 2));
        assertViolation("ck_ledger_transaction_transfer",
                () -> insertTransaction("DEPOSIT", transferId, depositId, USER_ID, 2));
        assertViolation("ck_ledger_transaction_transfer",
                () -> insertTransaction("OPENING_BALANCE", transferId, null, null, 2));
        assertViolation("ck_ledger_transaction_deposit",
                () -> insertTransaction("OPENING_BALANCE", null, depositId, null, 2));
        assertViolation("ck_ledger_transaction_type",
                () -> insertTransaction("WITHDRAWAL", null, null, USER_ID, 2));
    }

    @Test
    void onlyAnOpeningBalanceHasNoInitiator() {
        UUID transferId = storedTransfer().id();
        UUID depositId = storedDeposit().id();

        assertViolation("ck_ledger_transaction_initiator",
                () -> insertTransaction("TRANSFER", transferId, null, null, 2));
        assertViolation("ck_ledger_transaction_initiator",
                () -> insertTransaction("DEPOSIT", null, depositId, null, 2));
        assertViolation("ck_ledger_transaction_initiator",
                () -> insertTransaction("OPENING_BALANCE", null, null, USER_ID, 2));
    }

    @Test
    void transactionNeedsAtLeastTwoEntries() {
        assertViolation("ck_ledger_transaction_entry_count",
                () -> insertTransaction("OPENING_BALANCE", null, null, null, 1));
    }

    @ParameterizedTest
    @CsvSource({
            "1, COUNTER_CASH, false, DEBIT, 0.00, EUR, ck_ledger_entry_amount_positive",
            "1, COUNTER_CASH, false, DEBIT, -1.00, EUR, ck_ledger_entry_amount_positive",
            "1, COUNTER_CASH, false, DEBIT, 1.00, eur, ck_ledger_entry_currency_format",
            "1, COUNTER_CASH, false, debit, 1.00, EUR, ck_ledger_entry_direction",
            "1, VAULT, false, DEBIT, 1.00, EUR, ck_ledger_entry_ledger_account",
            "1, COUNTER_CASH, true, DEBIT, 1.00, EUR, ck_ledger_entry_account_id",
            "1, OPENING_BALANCE, true, DEBIT, 1.00, EUR, ck_ledger_entry_account_id",
            "1, CUSTOMER_DEPOSITS, false, DEBIT, 1.00, EUR, ck_ledger_entry_account_id",
            "0, COUNTER_CASH, false, DEBIT, 1.00, EUR, ck_ledger_entry_line_no"
    })
    void invalidEntryIsRejected(int lineNo, String ledgerAccount, boolean withAccountId, String direction,
            String amount, String currency, String constraint) {
        assertViolation(constraint, () -> transactionRunner.inTransaction(() -> {
            insertTransaction("OPENING_BALANCE", null, null, null, 2);
            insertEntry(lineNo, ledgerAccount, withAccountId ? a.id() : null, direction, amount, currency);
            return null;
        }));
        assertThat(storedRows()).isZero();
    }

    // --- rules about all entries, checked at commit ---

    /** The first entry alone is not balanced; this must not matter before the commit. */
    @Test
    void balancedEntriesInsertedOneByOneCanBeCommitted() {
        commitOpeningBalance(3, "DEBIT 10.00 EUR", "CREDIT 9.99 EUR", "CREDIT 0.01 EUR");

        assertThat(storedRows()).isEqualTo(4);
    }

    @Test
    void unbalancedTransactionCannotBeCommitted() {
        assertCommitRejected("is not balanced: debits 10.00, credits 9.99", 2, "DEBIT 10.00 EUR", "CREDIT 9.99 EUR");
    }

    @Test
    void entriesOfOnlyOneDirectionCannotBeCommitted() {
        assertCommitRejected("is not balanced: debits 20.00, credits 0", 2, "DEBIT 10.00 EUR", "DEBIT 10.00 EUR");
        assertCommitRejected("is not balanced: debits 0, credits 20.00", 2, "CREDIT 10.00 EUR", "CREDIT 10.00 EUR");
    }

    /** Also if every currency is balanced by itself. */
    @Test
    void differentCurrenciesCannotBeCommitted() {
        assertCommitRejected("has entries in 2 currencies", 2, "DEBIT 10.00 EUR", "CREDIT 10.00 USD");
        assertCommitRejected("has entries in 2 currencies", 4,
                "DEBIT 10.00 EUR", "CREDIT 10.00 EUR", "DEBIT 5.00 USD", "CREDIT 5.00 USD");
    }

    @Test
    void wrongNumberOfEntriesCannotBeCommitted() {
        assertCommitRejected("has 0 entries instead of 2", 2);
        assertCommitRejected("has 1 entries instead of 2", 2, "DEBIT 10.00 EUR");
        assertCommitRejected("has 2 entries instead of 3", 3, "DEBIT 10.00 EUR", "CREDIT 10.00 EUR");
    }

    /** The added entries are balanced by themselves, so only the number of entries gives them away. */
    @Test
    void balancedEntriesCannotBeAddedToAStoredTransaction() {
        commitOpeningBalance(2, "DEBIT 10.00 EUR", "CREDIT 10.00 EUR");

        assertViolation("has 4 entries instead of 2", () -> transactionRunner.inTransaction(() -> {
            insertEntry(3, "COUNTER_CASH", null, "DEBIT", "5.00", "EUR");
            insertEntry(4, "COUNTER_CASH", null, "CREDIT", "5.00", "EUR");
            return null;
        }));

        assertThat(storedRows()).isEqualTo(3);
    }

    private void commitOpeningBalance(int entryCount, String... entries) {
        commitOpeningBalance(new AtomicBoolean(), entryCount, entries);
    }

    private void commitOpeningBalance(AtomicBoolean allInserted, int entryCount, String... entries) {
        transactionRunner.inTransaction(() -> {
            insertTransaction("OPENING_BALANCE", null, null, null, entryCount);
            for (int i = 0; i < entries.length; i++) {
                String[] entry = entries[i].split(" ");
                insertEntry(i + 1, "COUNTER_CASH", null, entry[0], entry[1], entry[2]);
            }
            allInserted.set(true);
            return null;
        });
    }

    private void assertCommitRejected(String message, int entryCount, String... entries) {
        AtomicBoolean allInserted = new AtomicBoolean();

        assertViolation(message, () -> commitOpeningBalance(allInserted, entryCount, entries));

        assertThat(allInserted).as("every INSERT succeeded, only the commit failed").isTrue();
        assertThat(storedRows()).isZero();
    }

    // --- stored rows never change ---

    @ParameterizedTest
    @ValueSource(strings = {
            "UPDATE ledger_transaction SET posted_at = now() WHERE id = :id",
            "UPDATE ledger_entry SET amount = amount + 1 WHERE transaction_id = :id",
            "DELETE FROM ledger_transaction WHERE id = :id",
            "DELETE FROM ledger_entry WHERE transaction_id = :id",
            "INSERT INTO ledger_entry SELECT * FROM ledger_entry WHERE transaction_id = :id"
                    + " ON CONFLICT (transaction_id, line_no) DO UPDATE SET amount = 999"
    })
    void storedRowsCannotBeUpdatedOrDeleted(String sql) {
        LedgerTransaction transaction = LedgerTransaction.transfer(id, storedTransfer(), USER_ID);
        repository.save(transaction);

        assertViolation("never change", () -> jdbc.sql(sql).param("id", id).update());

        assertThat(repository.findById(id)).contains(transaction);
    }

    /** CASCADE would otherwise empty the ledger together with the tables it refers to. */
    @ParameterizedTest
    @ValueSource(strings = {"ledger_entry", "ledger_transaction, ledger_entry", "ledger_transaction CASCADE",
            "transfer CASCADE", "deposit CASCADE", "account CASCADE"})
    void ledgerCannotBeTruncated(String tables) {
        LedgerTransaction transaction = LedgerTransaction.transfer(id, storedTransfer(), USER_ID);
        repository.save(transaction);

        assertViolation("TRUNCATE is not allowed", () -> jdbc.sql("TRUNCATE " + tables).update());

        assertThat(repository.findById(id)).contains(transaction);
    }

    // --- helpers ---

    private static void assertViolation(String message, Runnable work) {
        assertThatThrownBy(work::run)
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasStackTraceContaining(message);
    }

    private void insertTransaction(String type, UUID transferId, UUID depositId, UUID initiatedBy, int entryCount) {
        jdbc.sql("""
                        INSERT INTO ledger_transaction
                            (id, type, transfer_id, deposit_id, initiated_by, posted_at, entry_count)
                        VALUES (:id, :type, CAST(:transferId AS uuid), CAST(:depositId AS uuid),
                                CAST(:initiatedBy AS uuid), now(), :entryCount)""")
                .param("id", id).param("type", type).param("transferId", transferId).param("depositId", depositId)
                .param("initiatedBy", initiatedBy).param("entryCount", entryCount).update();
    }

    private void insertEntry(int lineNo, String ledgerAccount, UUID accountId, String direction, String amount,
            String currency) {
        jdbc.sql("""
                        INSERT INTO ledger_entry
                            (transaction_id, line_no, ledger_account, account_id, direction, amount, currency)
                        VALUES (:id, :lineNo, :ledgerAccount, CAST(:accountId AS uuid), :direction, :amount, :currency)""")
                .param("id", id).param("lineNo", lineNo).param("ledgerAccount", ledgerAccount)
                .param("accountId", accountId).param("direction", direction).param("amount", new BigDecimal(amount))
                .param("currency", currency).update();
    }

    /** The transaction and its entries. */
    private int storedRows() {
        return jdbc.sql("SELECT (SELECT count(*) FROM ledger_transaction WHERE id = :id)"
                        + " + (SELECT count(*) FROM ledger_entry WHERE transaction_id = :id)")
                .param("id", id).query(Integer.class).single();
    }
}
