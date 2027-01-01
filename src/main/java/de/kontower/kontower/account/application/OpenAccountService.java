package de.kontower.kontower.account.application;

import de.kontower.kontower.account.domain.Account;
import de.kontower.kontower.account.domain.AccountStatus;
import de.kontower.kontower.account.domain.Iban;
import de.kontower.kontower.account.domain.Money;
import de.kontower.kontower.shared.application.Caller;
import de.kontower.kontower.shared.application.TransactionRunner;
import java.math.BigDecimal;
import java.util.Currency;
import java.util.Objects;
import java.util.UUID;

/**
 * Use case: open a new EUR account for an active customer with a system-generated IBAN.
 * <p>
 * The whole use case (the customer check, IBAN allocation, the uniqueness check and the save) runs in
 * one read-write transaction of the {@link TransactionRunner}: if the save fails, nothing is stored.
 * The customer is checked first, so a rejected request uses no account number.
 */
public class OpenAccountService {

    /** Upper bound for IBAN generation attempts when a generated IBAN is already assigned. */
    static final int MAX_IBAN_ATTEMPTS = 3;

    private static final Currency ACCOUNT_CURRENCY = Currency.getInstance("EUR");

    private final AccountRepository accountRepository;
    private final CustomerDirectory customerDirectory;
    private final IbanGenerator ibanGenerator;
    private final TransactionRunner transactionRunner;

    public OpenAccountService(AccountRepository accountRepository, CustomerDirectory customerDirectory,
            IbanGenerator ibanGenerator, TransactionRunner transactionRunner) {
        this.accountRepository = Objects.requireNonNull(accountRepository, "accountRepository must not be null");
        this.customerDirectory = Objects.requireNonNull(customerDirectory, "customerDirectory must not be null");
        this.ibanGenerator = Objects.requireNonNull(ibanGenerator, "ibanGenerator must not be null");
        this.transactionRunner = Objects.requireNonNull(transactionRunner, "transactionRunner must not be null");
    }

    /**
     * Opens a new ACTIVE account with a zero EUR balance. Customers open accounts only for themselves,
     * employees for every customer.
     *
     * @throws NullPointerException         if an argument is null
     * @throws CustomerNotEligibleException if the customer does not exist, is not active, or is somebody
     *                                      else than the calling customer
     * @throws IllegalStateException        if no unassigned IBAN could be obtained
     *                                      within {@value #MAX_IBAN_ATTEMPTS} attempts
     */
    public Account openAccount(Caller caller, UUID customerId) {
        Objects.requireNonNull(caller, "caller must not be null");
        Objects.requireNonNull(customerId, "customerId must not be null");

        return transactionRunner.inTransaction(() -> {
            if (!caller.mayAccess(customerId) || !customerDirectory.isActiveCustomer(customerId)) {
                throw new CustomerNotEligibleException();
            }

            Account account = new Account(
                    UUID.randomUUID(),
                    customerId,
                    nextUnassignedIban(),
                    Money.of(BigDecimal.ZERO, ACCOUNT_CURRENCY),
                    AccountStatus.ACTIVE);

            accountRepository.save(account);
            return account;
        });
    }

    private Iban nextUnassignedIban() {
        for (int attempt = 1; attempt <= MAX_IBAN_ATTEMPTS; attempt++) {
            Iban candidate = Objects.requireNonNull(ibanGenerator.generate(), "IbanGenerator returned null");
            if (!accountRepository.existsByIban(candidate)) {
                return candidate;
            }
        }
        throw new IllegalStateException(
                "could not obtain an unassigned IBAN after " + MAX_IBAN_ATTEMPTS + " attempts");
    }
}
