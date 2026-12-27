package de.kontower.kontower.account.domain;

import java.util.Objects;
import java.util.UUID;

/**
 * Bank account entity.
 * <p>
 * Identity is defined solely by {@link #id()}. {@code id}, {@code customerId} and {@code iban}
 * never change; {@code balance} and {@code status} change only through the domain methods
 * {@link #deposit}, {@link #withdraw}, {@link #transferTo}, {@link #freeze} and {@link #close}.
 * <p>
 * Status transitions:
 * <pre>
 *   ACTIVE ──freeze()──▶ FROZEN
 *   ACTIVE ──close()───▶ CLOSED   (balance must be zero)
 *   FROZEN ──close()───▶ CLOSED   (balance must be zero)
 * </pre>
 * {@code CLOSED} is final. {@code freeze()} on a FROZEN account and {@code close()} on a
 * CLOSED account are idempotent no-ops.
 * <p>
 * Rule violations caused by the account's current state throw {@link IllegalStateException};
 * invalid arguments throw {@link IllegalArgumentException}; null arguments throw
 * {@link NullPointerException}. Violations that callers need to tell apart have their own
 * subtypes: {@link AccountNotActiveException}, {@link CurrencyMismatchException},
 * {@link InsufficientFundsException}, {@link SameAccountTransferException} and
 * {@link TargetAccountUnavailableException}.
 */
public final class Account {

    private final UUID id;
    private final UUID customerId;
    private final Iban iban;
    private Money balance;
    private AccountStatus status;

    public Account(UUID id, UUID customerId, Iban iban, Money balance, AccountStatus status) {
        this.id = Objects.requireNonNull(id, "id must not be null");
        this.customerId = Objects.requireNonNull(customerId, "customerId must not be null");
        this.iban = Objects.requireNonNull(iban, "iban must not be null");
        this.balance = Objects.requireNonNull(balance, "balance must not be null");
        this.status = Objects.requireNonNull(status, "status must not be null");
        // A negative balance cannot exist: Money itself rejects negative amounts.
        if (status == AccountStatus.CLOSED && !isZero(balance)) {
            throw new IllegalArgumentException("a CLOSED account must have a zero balance");
        }
    }

    public void deposit(Money amount) {
        requireActive("deposit");
        requireValidAmount(amount);
        balance = balance.add(amount);
    }

    public void withdraw(Money amount) {
        requireActive("withdraw");
        requireValidAmount(amount);
        requireSufficientFunds(amount);
        balance = balance.subtract(amount);
    }

    /**
     * Checks the transfer rules that concern only this account and changes nothing. This allows a
     * caller to report problems of the sending account before it looks for the target.
     *
     * @throws AccountNotActiveException  if this account is not {@code ACTIVE}
     * @throws CurrencyMismatchException  if {@code amount} is not in this account's currency
     * @throws InsufficientFundsException if this account's balance is too low
     */
    public void requireCanTransfer(Money amount) {
        requireActive("transfer");
        requireValidAmount(amount);
        requireSufficientFunds(amount);
    }

    /**
     * Moves {@code amount} from this account to {@code target}. Every rule is checked before the
     * first balance changes, so a rejected transfer changes neither account.
     *
     * @throws SameAccountTransferException      if {@code target} is this account
     * @throws AccountNotActiveException         if this account is not {@code ACTIVE}
     * @throws CurrencyMismatchException         if {@code amount} is not in this account's currency
     * @throws InsufficientFundsException        if this account's balance is too low
     * @throws TargetAccountUnavailableException if {@code target} is not {@code ACTIVE} or has
     *                                           another currency
     */
    public void transferTo(Account target, Money amount) {
        Objects.requireNonNull(target, "target must not be null");
        if (id.equals(target.id) || iban.equals(target.iban)) {
            throw new SameAccountTransferException();
        }
        requireCanTransfer(amount);
        if (target.status != AccountStatus.ACTIVE || !amount.currency().equals(target.balance.currency())) {
            throw new TargetAccountUnavailableException();
        }

        Money newSourceBalance = balance.subtract(amount);
        Money newTargetBalance = target.balance.add(amount);
        balance = newSourceBalance;
        target.balance = newTargetBalance;
    }

    public void freeze() {
        switch (status) {
            case ACTIVE -> status = AccountStatus.FROZEN;
            case FROZEN -> { /* already frozen: no-op */ }
            case CLOSED -> throw new IllegalStateException("a CLOSED account cannot be frozen");
        }
    }

    public void close() {
        if (status == AccountStatus.CLOSED) {
            return; // already closed: no-op
        }
        if (!isZero(balance)) {
            throw new IllegalStateException(
                    "account can only be closed with a zero balance, current balance: "
                            + balance.amount().toPlainString());
        }
        status = AccountStatus.CLOSED;
    }

    public UUID id() {
        return id;
    }

    public UUID customerId() {
        return customerId;
    }

    public Iban iban() {
        return iban;
    }

    public Money balance() {
        return balance;
    }

    public AccountStatus status() {
        return status;
    }

    private void requireActive(String operation) {
        if (status != AccountStatus.ACTIVE) {
            throw new AccountNotActiveException(operation, status);
        }
    }

    private void requireValidAmount(Money amount) {
        Objects.requireNonNull(amount, "amount must not be null");
        if (!amount.currency().equals(balance.currency())) {
            throw new CurrencyMismatchException(balance.currency(), amount.currency());
        }
        if (isZero(amount)) {
            throw new IllegalArgumentException("amount must be positive");
        }
    }

    private void requireSufficientFunds(Money amount) {
        if (balance.amount().compareTo(amount.amount()) < 0) {
            throw new InsufficientFundsException();
        }
    }

    private static boolean isZero(Money money) {
        return money.amount().signum() == 0;
    }

    @Override
    public boolean equals(Object o) {
        return this == o || (o instanceof Account other && id.equals(other.id));
    }

    @Override
    public int hashCode() {
        return id.hashCode();
    }
}
