package de.kontower.kontower.account.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.util.Currency;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class AccountTest {

    private static final Currency EUR = Currency.getInstance("EUR");
    private static final Currency USD = Currency.getInstance("USD");
    /** Public example IBAN, not a real personal account. */
    private static final Iban IBAN = Iban.of("DE89370400440532013000");
    /** Fictional KontoWerk IBAN, used for the receiving account of a transfer. */
    private static final Iban TARGET_IBAN = Iban.of("DE66100200300010000001");

    private static Money eur(String amount) {
        return Money.of(new BigDecimal(amount), EUR);
    }

    private static Money usd(String amount) {
        return Money.of(new BigDecimal(amount), USD);
    }

    private static Account activeAccount(String balance) {
        return new Account(UUID.randomUUID(), UUID.randomUUID(), IBAN, eur(balance), AccountStatus.ACTIVE);
    }

    private static Account frozenAccount(String balance) {
        Account account = activeAccount(balance);
        account.freeze();
        return account;
    }

    private static Account closedAccount() {
        Account account = activeAccount("0.00");
        account.close();
        return account;
    }

    private static Account targetAccount(Money balance, AccountStatus status) {
        return new Account(UUID.randomUUID(), UUID.randomUUID(), TARGET_IBAN, balance, status);
    }

    // --- creation ---

    @Test
    void createsAccountWithValidFields() {
        UUID id = UUID.randomUUID();
        UUID customerId = UUID.randomUUID();

        Account account = new Account(id, customerId, IBAN, eur("100.00"), AccountStatus.ACTIVE);

        assertThat(account.id()).isEqualTo(id);
        assertThat(account.customerId()).isEqualTo(customerId);
        assertThat(account.iban()).isEqualTo(IBAN);
        assertThat(account.balance()).isEqualTo(eur("100.00"));
        assertThat(account.status()).isEqualTo(AccountStatus.ACTIVE);
    }

    @Test
    void rejectsNullId() {
        assertThatThrownBy(() -> new Account(null, UUID.randomUUID(), IBAN, eur("0"), AccountStatus.ACTIVE))
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("id");
    }

    @Test
    void rejectsNullCustomerId() {
        assertThatThrownBy(() -> new Account(UUID.randomUUID(), null, IBAN, eur("0"), AccountStatus.ACTIVE))
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("customerId");
    }

    @Test
    void rejectsNullIban() {
        assertThatThrownBy(() -> new Account(UUID.randomUUID(), UUID.randomUUID(), null, eur("0"), AccountStatus.ACTIVE))
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("iban");
    }

    @Test
    void rejectsNullBalance() {
        assertThatThrownBy(() -> new Account(UUID.randomUUID(), UUID.randomUUID(), IBAN, null, AccountStatus.ACTIVE))
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("balance");
    }

    @Test
    void rejectsNullStatus() {
        assertThatThrownBy(() -> new Account(UUID.randomUUID(), UUID.randomUUID(), IBAN, eur("0"), null))
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("status");
    }

    @Test
    void negativeInitialBalanceCannotBeCreated() {
        // Money already rejects negative amounts, so no Account with a negative balance can exist.
        assertThatThrownBy(() -> activeAccount("-0.01"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("negative");
    }

    @Test
    void rejectsClosedAccountWithNonZeroBalance() {
        assertThatThrownBy(() -> new Account(UUID.randomUUID(), UUID.randomUUID(), IBAN, eur("1.00"), AccountStatus.CLOSED))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("zero balance");
    }

    // --- deposit ---

    @Test
    void depositIncreasesBalance() {
        Account account = activeAccount("100.00");

        account.deposit(eur("25.50"));

        assertThat(account.balance()).isEqualTo(eur("125.50"));
    }

    @Test
    void rejectsDepositWithWrongCurrency() {
        Account account = activeAccount("100.00");

        assertThatThrownBy(() -> account.deposit(Money.of(new BigDecimal("10.00"), USD)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("currency");
        assertThat(account.balance()).isEqualTo(eur("100.00"));
    }

    @Test
    void rejectsDepositOfZero() {
        Account account = activeAccount("100.00");

        assertThatThrownBy(() -> account.deposit(eur("0.00")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("positive");
    }

    @Test
    void negativeDepositAmountCannotBeCreated() {
        // A negative Money cannot be constructed, so a negative deposit never reaches the account.
        assertThatThrownBy(() -> activeAccount("100.00").deposit(eur("-5.00")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("negative");
    }

    @Test
    void rejectsNullDeposit() {
        assertThatThrownBy(() -> activeAccount("100.00").deposit(null))
                .isInstanceOf(NullPointerException.class);
    }

    // --- rule violations have their own exception types ---

    @Test
    void depositToFrozenAccountThrowsAccountNotActive() {
        Account account = frozenAccount("100.00");

        assertThatThrownBy(() -> account.deposit(eur("10.00")))
                .isInstanceOf(AccountNotActiveException.class)
                .hasMessage("cannot deposit: account is FROZEN");
        assertThat(account.balance()).isEqualTo(eur("100.00"));
    }

    @Test
    void depositToClosedAccountThrowsAccountNotActive() {
        Account account = closedAccount();

        assertThatThrownBy(() -> account.deposit(eur("10.00")))
                .isInstanceOf(AccountNotActiveException.class)
                .hasMessage("cannot deposit: account is CLOSED");
        assertThat(account.balance()).isEqualTo(eur("0.00"));
    }

    @Test
    void depositInOtherCurrencyThrowsCurrencyMismatch() {
        Account account = activeAccount("100.00");

        assertThatThrownBy(() -> account.deposit(Money.of(new BigDecimal("10.00"), USD)))
                .isInstanceOf(CurrencyMismatchException.class)
                .hasMessage("currency mismatch: account is in EUR but amount is in USD");
        assertThat(account.balance()).isEqualTo(eur("100.00"));
    }

    @Test
    void withdrawReportsTheSameRuleViolationTypes() {
        Account frozen = frozenAccount("100.00");
        Account active = activeAccount("100.00");

        assertThatThrownBy(() -> frozen.withdraw(eur("10.00")))
                .isInstanceOf(AccountNotActiveException.class)
                .hasMessage("cannot withdraw: account is FROZEN");
        assertThatThrownBy(() -> active.withdraw(Money.of(new BigDecimal("10.00"), USD)))
                .isInstanceOf(CurrencyMismatchException.class);
        assertThat(frozen.balance()).isEqualTo(eur("100.00"));
        assertThat(active.balance()).isEqualTo(eur("100.00"));
    }

    // --- withdraw ---

    @Test
    void withdrawDecreasesBalance() {
        Account account = activeAccount("100.00");

        account.withdraw(eur("40.25"));

        assertThat(account.balance()).isEqualTo(eur("59.75"));
    }

    @Test
    void withdrawingEntireBalanceLeavesZero() {
        Account account = activeAccount("100.00");

        account.withdraw(eur("100.00"));

        assertThat(account.balance()).isEqualTo(eur("0.00"));
    }

    @Test
    void rejectsWithdrawalExceedingBalance() {
        Account account = activeAccount("100.00");

        assertThatThrownBy(() -> account.withdraw(eur("100.01")))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("insufficient funds");
        assertThat(account.balance()).isEqualTo(eur("100.00"));
    }

    @Test
    void withdrawalExceedingBalanceThrowsInsufficientFundsWithoutRevealingTheBalance() {
        Account account = activeAccount("100.00");

        assertThatThrownBy(() -> account.withdraw(eur("100.01")))
                .isInstanceOf(InsufficientFundsException.class)
                .hasMessage("insufficient funds");
        assertThat(account.balance()).isEqualTo(eur("100.00"));
    }

    @Test
    void rejectsWithdrawalWithWrongCurrency() {
        Account account = activeAccount("100.00");

        assertThatThrownBy(() -> account.withdraw(Money.of(new BigDecimal("10.00"), USD)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("currency");
        assertThat(account.balance()).isEqualTo(eur("100.00"));
    }

    @Test
    void rejectsWithdrawalOfZero() {
        assertThatThrownBy(() -> activeAccount("100.00").withdraw(eur("0.00")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("positive");
    }

    // --- transferTo ---

    @Test
    void transferMovesTheAmountFromSourceToTarget() {
        Account source = activeAccount("100.00");
        Account target = targetAccount(eur("20.00"), AccountStatus.ACTIVE);

        source.transferTo(target, eur("30.25"));

        assertThat(source.balance()).isEqualTo(eur("69.75"));
        assertThat(target.balance()).isEqualTo(eur("50.25"));
    }

    @Test
    void transferOfTheEntireBalanceLeavesZero() {
        Account source = activeAccount("100.00");
        Account target = targetAccount(eur("0.00"), AccountStatus.ACTIVE);

        source.transferTo(target, eur("100.00"));

        assertThat(source.balance()).isEqualTo(eur("0.00"));
        assertThat(target.balance()).isEqualTo(eur("100.00"));
    }

    @Test
    void transferExceedingTheBalanceChangesNeitherAccount() {
        assertRejectedTransfer(activeAccount("100.00"), targetAccount(eur("20.00"), AccountStatus.ACTIVE),
                eur("100.01"), InsufficientFundsException.class, "insufficient funds");
    }

    @Test
    void transferFromFrozenOrClosedAccountChangesNeitherAccount() {
        assertRejectedTransfer(frozenAccount("100.00"), targetAccount(eur("20.00"), AccountStatus.ACTIVE),
                eur("10.00"), AccountNotActiveException.class, "cannot transfer: account is FROZEN");
        assertRejectedTransfer(closedAccount(), targetAccount(eur("20.00"), AccountStatus.ACTIVE),
                eur("10.00"), AccountNotActiveException.class, "cannot transfer: account is CLOSED");
    }

    @Test
    void transferInAnotherCurrencyThanTheSourceChangesNeitherAccount() {
        assertRejectedTransfer(activeAccount("100.00"), targetAccount(usd("20.00"), AccountStatus.ACTIVE),
                usd("10.00"), CurrencyMismatchException.class,
                "currency mismatch: account is in EUR but amount is in USD");
    }

    /** One message for every problem with the target, so the sender learns nothing about that account. */
    @Test
    void unusableTargetAlwaysGivesTheSameMessageAndChangesNeitherAccount() {
        for (Account target : List.of(
                targetAccount(eur("20.00"), AccountStatus.FROZEN),
                targetAccount(eur("0.00"), AccountStatus.CLOSED),
                targetAccount(usd("20.00"), AccountStatus.ACTIVE))) {
            assertRejectedTransfer(activeAccount("100.00"), target, eur("10.00"),
                    TargetAccountUnavailableException.class, "the target account cannot receive this transfer");
        }
    }

    @Test
    void transferToTheSameAccountObjectIsRejected() {
        Account account = activeAccount("100.00");

        assertRejectedTransfer(account, account, eur("10.00"), SameAccountTransferException.class,
                "source and target account must be different");
    }

    /** The JPA adapter returns a new object for every read, so the same account can be two objects. */
    @Test
    void transferToAnotherObjectOfTheSameAccountIsRejected() {
        Account source = activeAccount("100.00");
        Account sameAccount = new Account(
                source.id(), source.customerId(), source.iban(), source.balance(), source.status());

        assertRejectedTransfer(source, sameAccount, eur("10.00"), SameAccountTransferException.class,
                "source and target account must be different");
    }

    @Test
    void transferOfZeroChangesNeitherAccount() {
        assertRejectedTransfer(activeAccount("100.00"), targetAccount(eur("20.00"), AccountStatus.ACTIVE),
                eur("0.00"), IllegalArgumentException.class, "amount must be positive");
    }

    @Test
    void transferRejectsNullArguments() {
        Account source = activeAccount("100.00");
        Account target = targetAccount(eur("20.00"), AccountStatus.ACTIVE);

        assertRejectedTransfer(source, target, null, NullPointerException.class, "amount must not be null");
        assertThatThrownBy(() -> source.transferTo(null, eur("10.00")))
                .isInstanceOf(NullPointerException.class)
                .hasMessage("target must not be null");
        assertThat(source.balance()).isEqualTo(eur("100.00"));
    }

    @Test
    void sourceRulesCanBeCheckedWithoutATarget() {
        Account account = activeAccount("100.00");

        account.requireCanTransfer(eur("100.00"));

        assertThatThrownBy(() -> account.requireCanTransfer(eur("100.01")))
                .isInstanceOf(InsufficientFundsException.class);
        assertThatThrownBy(() -> account.requireCanTransfer(usd("1.00")))
                .isInstanceOf(CurrencyMismatchException.class);
        assertThatThrownBy(() -> frozenAccount("100.00").requireCanTransfer(eur("1.00")))
                .isInstanceOf(AccountNotActiveException.class);
        assertThat(account.balance()).isEqualTo(eur("100.00"));
    }

    private static void assertRejectedTransfer(Account source, Account target, Money amount,
            Class<? extends Exception> expectedType, String expectedMessage) {
        Money sourceBefore = source.balance();
        Money targetBefore = target.balance();

        assertThatThrownBy(() -> source.transferTo(target, amount))
                .isExactlyInstanceOf(expectedType)
                .hasMessage(expectedMessage);

        assertThat(source.balance()).isEqualTo(sourceBefore);
        assertThat(target.balance()).isEqualTo(targetBefore);
    }

    // --- frozen / closed accounts ---

    @Test
    void frozenAccountCannotReceiveDeposit() {
        Account account = frozenAccount("100.00");

        assertThatThrownBy(() -> account.deposit(eur("10.00")))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("FROZEN");
        assertThat(account.balance()).isEqualTo(eur("100.00"));
    }

    @Test
    void frozenAccountCannotWithdraw() {
        Account account = frozenAccount("100.00");

        assertThatThrownBy(() -> account.withdraw(eur("10.00")))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("FROZEN");
        assertThat(account.balance()).isEqualTo(eur("100.00"));
    }

    @Test
    void closedAccountCannotReceiveDeposit() {
        Account account = closedAccount();

        assertThatThrownBy(() -> account.deposit(eur("10.00")))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("CLOSED");
    }

    @Test
    void closedAccountCannotWithdraw() {
        Account account = closedAccount();

        assertThatThrownBy(() -> account.withdraw(eur("10.00")))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("CLOSED");
    }

    // --- freeze ---

    @Test
    void activeAccountCanBeFrozen() {
        Account account = activeAccount("100.00");

        account.freeze();

        assertThat(account.status()).isEqualTo(AccountStatus.FROZEN);
    }

    @Test
    void freezingFrozenAccountIsNoOp() {
        Account account = frozenAccount("100.00");

        account.freeze();

        assertThat(account.status()).isEqualTo(AccountStatus.FROZEN);
    }

    @Test
    void closedAccountCannotBeFrozen() {
        Account account = closedAccount();

        assertThatThrownBy(account::freeze)
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("CLOSED");
        assertThat(account.status()).isEqualTo(AccountStatus.CLOSED);
    }

    // --- close ---

    @Test
    void accountWithZeroBalanceCanBeClosed() {
        Account account = activeAccount("0.00");

        account.close();

        assertThat(account.status()).isEqualTo(AccountStatus.CLOSED);
    }

    @Test
    void frozenAccountWithZeroBalanceCanBeClosed() {
        Account account = frozenAccount("0.00");

        account.close();

        assertThat(account.status()).isEqualTo(AccountStatus.CLOSED);
    }

    @Test
    void accountWithNonZeroBalanceCannotBeClosed() {
        Account account = activeAccount("0.01");

        assertThatThrownBy(account::close)
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("zero balance");
        assertThat(account.status()).isEqualTo(AccountStatus.ACTIVE);
    }

    @Test
    void closingClosedAccountIsNoOp() {
        Account account = closedAccount();

        account.close();

        assertThat(account.status()).isEqualTo(AccountStatus.CLOSED);
    }

    @Test
    void closedAccountCannotBeReopened() {
        // There is no reopen operation; no remaining operation moves a CLOSED account out of CLOSED.
        Account account = closedAccount();

        assertThatThrownBy(account::freeze).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> account.deposit(eur("1.00"))).isInstanceOf(IllegalStateException.class);
        account.close();

        assertThat(account.status()).isEqualTo(AccountStatus.CLOSED);
    }

    // --- identity ---

    @Test
    void accountsWithSameIdAreEqualRegardlessOfOtherFields() {
        UUID id = UUID.randomUUID();
        Account first = new Account(id, UUID.randomUUID(), IBAN, eur("100.00"), AccountStatus.ACTIVE);
        Account second = new Account(id, UUID.randomUUID(), IBAN, eur("0.00"), AccountStatus.CLOSED);

        assertThat(first).isEqualTo(second);
    }

    @Test
    void accountsWithDifferentIdsAreNotEqual() {
        UUID customerId = UUID.randomUUID();
        Account first = new Account(UUID.randomUUID(), customerId, IBAN, eur("100.00"), AccountStatus.ACTIVE);
        Account second = new Account(UUID.randomUUID(), customerId, IBAN, eur("100.00"), AccountStatus.ACTIVE);

        assertThat(first).isNotEqualTo(second);
    }

    @Test
    void hashCodeIsConsistentWithEquals() {
        UUID id = UUID.randomUUID();
        Account first = new Account(id, UUID.randomUUID(), IBAN, eur("100.00"), AccountStatus.ACTIVE);
        Account second = new Account(id, UUID.randomUUID(), IBAN, eur("5.00"), AccountStatus.FROZEN);

        assertThat(first.hashCode()).isEqualTo(second.hashCode());
    }

    @Test
    void hashCodeDoesNotChangeWhenBalanceOrStatusChanges() {
        Account account = activeAccount("100.00");
        int before = account.hashCode();

        account.withdraw(eur("100.00"));
        account.close();

        assertThat(account.hashCode()).isEqualTo(before);
    }

    @Test
    void accountIsNotEqualToNullOrOtherType() {
        Account account = activeAccount("1.00");

        assertThat(account).isNotEqualTo(null);
        assertThat(account).isNotEqualTo(account.id());
    }
}
