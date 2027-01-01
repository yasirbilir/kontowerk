package de.kontower.kontower.account.application;

import de.kontower.kontower.account.domain.Transfer;
import de.kontower.kontower.shared.application.Caller;
import de.kontower.kontower.shared.application.TransactionRunner;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * Use case: list the outgoing and incoming transfers of an account, in a read-only transaction of
 * the {@link TransactionRunner}. Deposits are not transfers and do not appear.
 */
public class GetTransferHistoryService {

    private final AccountRepository accountRepository;
    private final TransferRepository transferRepository;
    private final TransactionRunner transactionRunner;

    public GetTransferHistoryService(AccountRepository accountRepository, TransferRepository transferRepository,
            TransactionRunner transactionRunner) {
        this.accountRepository = Objects.requireNonNull(accountRepository, "accountRepository must not be null");
        this.transferRepository = Objects.requireNonNull(transferRepository, "transferRepository must not be null");
        this.transactionRunner = Objects.requireNonNull(transactionRunner, "transactionRunner must not be null");
    }

    /**
     * Returns one page, newest first; see {@link TransferRepository#findByAccountId}.
     *
     * @throws NullPointerException     if {@code caller} or {@code accountId} is null
     * @throws AccountNotFoundException if no account with this id exists, or the caller may not see it
     */
    public List<Transfer> getHistory(Caller caller, UUID accountId, int page, int size) {
        Objects.requireNonNull(caller, "caller must not be null");
        Objects.requireNonNull(accountId, "accountId must not be null");
        return transactionRunner.inReadOnlyTransaction(() -> {
            accountRepository.findById(accountId)
                    .filter(account -> caller.mayAccess(account.customerId()))
                    .orElseThrow(() -> new AccountNotFoundException(accountId));
            return transferRepository.findByAccountId(accountId, page, size);
        });
    }
}
