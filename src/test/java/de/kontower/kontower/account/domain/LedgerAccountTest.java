package de.kontower.kontower.account.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

class LedgerAccountTest {

    private static final UUID ACCOUNT_ID = UUID.randomUUID();

    @Test
    void customerDepositsBelongToOneAccount() {
        LedgerAccount account = LedgerAccount.customerDeposits(ACCOUNT_ID);

        assertThat(account.type()).isEqualTo(LedgerAccount.Type.CUSTOMER_DEPOSITS);
        assertThat(account.accountId()).isEqualTo(ACCOUNT_ID);
        assertThat(account).isEqualTo(LedgerAccount.customerDeposits(ACCOUNT_ID))
                .isNotEqualTo(LedgerAccount.customerDeposits(UUID.randomUUID()));
    }

    @Test
    void customerDepositsWithoutAnAccountAreRejected() {
        assertThatThrownBy(() -> LedgerAccount.customerDeposits(null))
                .isInstanceOf(NullPointerException.class).hasMessage("accountId must not be null");
    }

    @Test
    void technicalAccountsHaveNoAccountId() {
        assertThat(LedgerAccount.COUNTER_CASH)
                .isEqualTo(new LedgerAccount(LedgerAccount.Type.COUNTER_CASH, null));
        assertThat(LedgerAccount.OPENING_BALANCE)
                .isEqualTo(new LedgerAccount(LedgerAccount.Type.OPENING_BALANCE, null));
    }

    @ParameterizedTest
    @EnumSource(value = LedgerAccount.Type.class, names = {"COUNTER_CASH", "OPENING_BALANCE"})
    void technicalAccountsWithAnAccountIdAreRejected(LedgerAccount.Type type) {
        assertThatThrownBy(() -> new LedgerAccount(type, ACCOUNT_ID))
                .isInstanceOf(IllegalArgumentException.class).hasMessage(type + " must not have an accountId");
    }

    @Test
    void rejectsMissingType() {
        assertThatThrownBy(() -> new LedgerAccount(null, ACCOUNT_ID))
                .isInstanceOf(NullPointerException.class).hasMessage("type must not be null");
    }
}
