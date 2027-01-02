package de.kontower.kontower.account.domain;

import static de.kontower.kontower.account.domain.LedgerTransactionType.DEPOSIT;
import static de.kontower.kontower.account.domain.LedgerTransactionType.OPENING_BALANCE;
import static de.kontower.kontower.account.domain.LedgerTransactionType.TRANSFER;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.lang.reflect.Modifier;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Currency;
import java.util.List;
import java.util.UUID;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;

class LedgerTransactionTest {

    private static final UUID ID = UUID.randomUUID();
    private static final UUID TRANSFER_ID = UUID.randomUUID();
    private static final UUID DEPOSIT_ID = UUID.randomUUID();
    private static final UUID USER_ID = UUID.randomUUID();
    private static final UUID ACCOUNT_A = UUID.randomUUID();
    private static final UUID ACCOUNT_B = UUID.randomUUID();
    private static final LedgerAccount A = LedgerAccount.customerDeposits(ACCOUNT_A);
    private static final LedgerAccount B = LedgerAccount.customerDeposits(ACCOUNT_B);
    private static final Instant NOW = Instant.parse("2027-01-02T10:15:30.123456Z");

    private static Money money(String amount, String currency) {
        return Money.of(new BigDecimal(amount), Currency.getInstance(currency));
    }

    private static Money eur(String amount) {
        return money(amount, "EUR");
    }

    private static List<LedgerEntry> balanced() {
        return List.of(LedgerEntry.debit(A, eur("10.00")), LedgerEntry.credit(B, eur("10.00")));
    }

    private static LedgerTransaction transferWith(LedgerEntry... entries) {
        return new LedgerTransaction(ID, TRANSFER, TRANSFER_ID, null, USER_ID, NOW, List.of(entries));
    }

    private static LedgerTransaction withReferences(
            LedgerTransactionType type, UUID transferId, UUID depositId, UUID initiatedBy) {
        return new LedgerTransaction(ID, type, transferId, depositId, initiatedBy, NOW, balanced());
    }

    private static void assertRejected(String message, ThrowingCallable creation) {
        assertThatThrownBy(creation).isInstanceOf(IllegalArgumentException.class).hasMessage(message);
    }

    private static void assertNullRejected(String name, ThrowingCallable creation) {
        assertThatThrownBy(creation).isInstanceOf(NullPointerException.class).hasMessage(name + " must not be null");
    }

    // --- factories ---

    private static Transfer transfer() {
        return new Transfer(TRANSFER_ID, ACCOUNT_A, Iban.of("DE66100200300010000001"),
                ACCOUNT_B, Iban.of("DE39100200300010000002"), eur("25.50"), NOW, UUID.randomUUID());
    }

    private static Deposit deposit() {
        return new Deposit(DEPOSIT_ID, ACCOUNT_A, eur("25.50"), eur("125.50"), NOW, UUID.randomUUID());
    }

    @Test
    void transferDebitsTheSourceAndCreditsTheTarget() {
        assertThat(LedgerTransaction.transfer(ID, transfer(), USER_ID)).isEqualTo(new LedgerTransaction(
                ID, TRANSFER, TRANSFER_ID, null, USER_ID, NOW,
                List.of(LedgerEntry.debit(A, eur("25.50")), LedgerEntry.credit(B, eur("25.50")))));
    }

    /** The deposited amount is posted, not the balance after it. */
    @Test
    void depositDebitsTheCounterCashAndCreditsTheCustomer() {
        assertThat(LedgerTransaction.deposit(ID, deposit(), USER_ID)).isEqualTo(new LedgerTransaction(
                ID, DEPOSIT, null, DEPOSIT_ID, USER_ID, NOW,
                List.of(LedgerEntry.debit(LedgerAccount.COUNTER_CASH, eur("25.50")),
                        LedgerEntry.credit(A, eur("25.50")))));
    }

    @Test
    void openingBalanceCreditsTheCustomerAndHasNoInitiator() {
        assertThat(LedgerTransaction.openingBalance(ID, ACCOUNT_A, eur("125.50"), NOW)).isEqualTo(
                new LedgerTransaction(ID, OPENING_BALANCE, null, null, null, NOW,
                        List.of(LedgerEntry.debit(LedgerAccount.OPENING_BALANCE, eur("125.50")),
                                LedgerEntry.credit(A, eur("125.50")))));
    }

    @Test
    void openingBalanceOfZeroIsRejected() {
        assertRejected("amount must be positive",
                () -> LedgerTransaction.openingBalance(ID, ACCOUNT_A, eur("0.00"), NOW));
    }

    @Test
    void factoriesRejectMissingValues() {
        assertNullRejected("transfer", () -> LedgerTransaction.transfer(ID, null, USER_ID));
        assertNullRejected("deposit", () -> LedgerTransaction.deposit(ID, null, USER_ID));
        assertNullRejected("accountId", () -> LedgerTransaction.openingBalance(ID, null, eur("1.00"), NOW));
        assertNullRejected("amount", () -> LedgerTransaction.openingBalance(ID, ACCOUNT_A, null, NOW));
        assertRejected("TRANSFER must have initiatedBy", () -> LedgerTransaction.transfer(ID, transfer(), null));
        assertRejected("DEPOSIT must have initiatedBy", () -> LedgerTransaction.deposit(ID, deposit(), null));
    }

    // --- balance of the entries ---

    @Test
    void acceptsSeveralEntriesIfTheirTotalsAreEqual() {
        LedgerTransaction transaction = transferWith(LedgerEntry.debit(A, eur("10.00")),
                LedgerEntry.credit(B, eur("9.99")), LedgerEntry.credit(LedgerAccount.COUNTER_CASH, eur("0.01")));

        assertThat(transaction.entries()).hasSize(3);
    }

    @Test
    void rejectsDifferentTotals() {
        assertRejected("debits and credits must be equal: 10.00 vs 9.99",
                () -> transferWith(LedgerEntry.debit(A, eur("10.00")), LedgerEntry.credit(B, eur("9.99"))));
        assertRejected("debits and credits must be equal: 10.00 vs 20.00",
                () -> transferWith(LedgerEntry.debit(A, eur("10.00")),
                        LedgerEntry.credit(B, eur("10.00")), LedgerEntry.credit(B, eur("10.00"))));
    }

    @Test
    void rejectsFewerThanTwoEntries() {
        String message = "a ledger transaction must have at least two entries";
        assertRejected(message, () -> transferWith());
        assertRejected(message, () -> transferWith(LedgerEntry.debit(A, eur("10.00"))));
        assertRejected(message, () -> transferWith(LedgerEntry.credit(A, eur("10.00"))));
    }

    @Test
    void rejectsEntriesOfOnlyOneDirection() {
        assertRejected("a ledger transaction must have at least one CREDIT entry",
                () -> transferWith(LedgerEntry.debit(A, eur("10.00")), LedgerEntry.debit(B, eur("10.00"))));
        assertRejected("a ledger transaction must have at least one DEBIT entry",
                () -> transferWith(LedgerEntry.credit(A, eur("10.00")), LedgerEntry.credit(B, eur("10.00"))));
    }

    @Test
    void rejectsDifferentCurrencies() {
        String message = "all entries must have the same currency";
        assertRejected(message,
                () -> transferWith(LedgerEntry.debit(A, eur("10.00")), LedgerEntry.credit(B, money("10.00", "USD"))));
        // Also if every currency is balanced by itself.
        assertRejected(message, () -> transferWith(
                LedgerEntry.debit(A, eur("10.00")), LedgerEntry.credit(B, eur("10.00")),
                LedgerEntry.debit(A, money("5.00", "USD")), LedgerEntry.credit(B, money("5.00", "USD"))));
    }

    // --- references and initiator ---

    @Test
    void transferNeedsOnlyATransferId() {
        assertThat(withReferences(TRANSFER, TRANSFER_ID, null, USER_ID).transferId()).isEqualTo(TRANSFER_ID);
        assertRejected("TRANSFER must have a transferId", () -> withReferences(TRANSFER, null, null, USER_ID));
        assertRejected("TRANSFER must have a transferId", () -> withReferences(TRANSFER, null, DEPOSIT_ID, USER_ID));
        assertRejected("TRANSFER must not have a depositId",
                () -> withReferences(TRANSFER, TRANSFER_ID, DEPOSIT_ID, USER_ID));
    }

    @Test
    void depositNeedsOnlyADepositId() {
        assertThat(withReferences(DEPOSIT, null, DEPOSIT_ID, USER_ID).depositId()).isEqualTo(DEPOSIT_ID);
        assertRejected("DEPOSIT must have a depositId", () -> withReferences(DEPOSIT, null, null, USER_ID));
        assertRejected("DEPOSIT must not have a transferId",
                () -> withReferences(DEPOSIT, TRANSFER_ID, null, USER_ID));
        assertRejected("DEPOSIT must not have a transferId",
                () -> withReferences(DEPOSIT, TRANSFER_ID, DEPOSIT_ID, USER_ID));
    }

    @Test
    void openingBalanceHasNoReferences() {
        assertRejected("OPENING_BALANCE must not have a transferId",
                () -> withReferences(OPENING_BALANCE, TRANSFER_ID, null, null));
        assertRejected("OPENING_BALANCE must not have a depositId",
                () -> withReferences(OPENING_BALANCE, null, DEPOSIT_ID, null));
    }

    @Test
    void openingBalanceMustNotHaveAnInitiator() {
        assertThat(withReferences(OPENING_BALANCE, null, null, null).initiatedBy()).isNull();
        assertRejected("OPENING_BALANCE must not have initiatedBy",
                () -> withReferences(OPENING_BALANCE, null, null, USER_ID));
    }

    @Test
    void transferAndDepositMustHaveAnInitiator() {
        assertThat(withReferences(TRANSFER, TRANSFER_ID, null, USER_ID).initiatedBy()).isEqualTo(USER_ID);
        assertThat(withReferences(DEPOSIT, null, DEPOSIT_ID, USER_ID).initiatedBy()).isEqualTo(USER_ID);
        assertRejected("TRANSFER must have initiatedBy", () -> withReferences(TRANSFER, TRANSFER_ID, null, null));
        assertRejected("DEPOSIT must have initiatedBy", () -> withReferences(DEPOSIT, null, DEPOSIT_ID, null));
    }

    // --- immutability ---

    @Test
    void laterChangesToThePassedListHaveNoEffect() {
        List<LedgerEntry> entries = new ArrayList<>(balanced());
        LedgerTransaction transaction = new LedgerTransaction(ID, TRANSFER, TRANSFER_ID, null, USER_ID, NOW, entries);

        entries.clear();

        assertThat(transaction.entries()).isEqualTo(balanced());
    }

    @Test
    void returnedListCannotBeChanged() {
        List<LedgerEntry> entries = LedgerTransaction.transfer(ID, transfer(), USER_ID).entries();

        assertThatThrownBy(() -> entries.add(entries.getFirst())).isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> entries.set(0, entries.getLast())).isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(entries::removeFirst).isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(entries::clear).isInstanceOf(UnsupportedOperationException.class);
    }

    /** Records have only final fields and no setters, and no class can extend them. */
    @ParameterizedTest
    @ValueSource(classes = {LedgerTransaction.class, LedgerEntry.class, LedgerAccount.class})
    void ledgerTypesCannotBeChangedAfterCreation(Class<?> type) {
        assertThat(type.isRecord()).isTrue();
        assertThat(Modifier.isFinal(type.getModifiers())).isTrue();
        assertThat(Arrays.stream(type.getDeclaredFields()))
                .allSatisfy(field -> assertThat(Modifier.isFinal(field.getModifiers())).isTrue());
    }

    // --- other values ---

    /** PostgreSQL stores microseconds; without this, a stored transaction would differ from the original. */
    @Test
    void cutsTheTimeToMicroseconds() {
        assertThat(LedgerTransaction.openingBalance(ID, ACCOUNT_A, eur("1.00"), NOW.plusNanos(789)).postedAt())
                .isEqualTo(NOW);
    }

    @ParameterizedTest
    @EnumSource(LedgerTransactionType.class)
    void rejectsNullValuesForEveryType(LedgerTransactionType type) {
        UUID transferId = type == TRANSFER ? TRANSFER_ID : null;
        UUID depositId = type == DEPOSIT ? DEPOSIT_ID : null;
        UUID initiatedBy = type == OPENING_BALANCE ? null : USER_ID;
        assertNullRejected("id",
                () -> new LedgerTransaction(null, type, transferId, depositId, initiatedBy, NOW, balanced()));
        assertNullRejected("postedAt",
                () -> new LedgerTransaction(ID, type, transferId, depositId, initiatedBy, null, balanced()));
        assertNullRejected("entries",
                () -> new LedgerTransaction(ID, type, transferId, depositId, initiatedBy, NOW, null));
        assertThatThrownBy(() -> new LedgerTransaction(ID, type, transferId, depositId, initiatedBy, NOW,
                Arrays.asList(balanced().getFirst(), null))).isInstanceOf(NullPointerException.class);
    }

    @Test
    void rejectsMissingType() {
        assertNullRejected("type", () -> new LedgerTransaction(ID, null, null, null, USER_ID, NOW, balanced()));
    }
}
