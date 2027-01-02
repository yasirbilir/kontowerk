package de.kontower.kontower.shared.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

import java.util.UUID;
import org.junit.jupiter.api.Test;

class CallerTest {

    private static final UUID ADA = UUID.randomUUID();
    private static final UUID GRACE = UUID.randomUUID();
    private static final UUID USER = UUID.randomUUID();

    @Test
    void customerMayAccessOnlyTheirOwnData() {
        Caller ada = Caller.customer(USER, ADA);

        assertThat(ada.isCustomer(ADA)).isTrue();
        assertThat(ada.mayAccess(ADA)).isTrue();
        assertThat(ada.isCustomer(GRACE)).isFalse();
        assertThat(ada.mayAccess(GRACE)).isFalse();
    }

    @Test
    void employeeMayAccessEverybodyButIsNoCustomer() {
        assertThat(Caller.employee(USER).mayAccess(ADA)).isTrue();
        assertThat(Caller.employee(USER).isCustomer(ADA)).isFalse();
    }

    /** Otherwise a missing id would silently make somebody an employee. */
    @Test
    void customerWithoutIdIsRejected() {
        assertThatNullPointerException().isThrownBy(() -> Caller.customer(USER, null));
        assertThatNullPointerException().isThrownBy(() -> Caller.employee(USER).mayAccess(null));
    }

    @Test
    void knowsTheUser() {
        assertThat(Caller.employee(USER).userId()).isEqualTo(USER);
        assertThat(Caller.customer(USER, ADA).userId()).isEqualTo(USER);
    }

    /** The user id must never be taken for the customer id: it would open somebody else's data. */
    @Test
    void userIdGivesNoAccess() {
        assertThat(Caller.customer(USER, ADA).isCustomer(USER)).isFalse();
        assertThat(Caller.customer(USER, ADA).mayAccess(USER)).isFalse();
        assertThat(Caller.employee(USER).isCustomer(USER)).isFalse();
    }

    /** Otherwise an operation could be recorded without anybody who started it. */
    @Test
    void callerWithoutUserIsRejected() {
        assertThatNullPointerException().isThrownBy(() -> Caller.employee(null)).withMessageContaining("userId");
        assertThatNullPointerException().isThrownBy(() -> Caller.customer(null, ADA)).withMessageContaining("userId");
    }

    @Test
    void equalsAndToString() {
        UUID otherUser = UUID.randomUUID();
        assertThat(Caller.customer(USER, ADA)).isEqualTo(Caller.customer(USER, ADA))
                .hasSameHashCodeAs(Caller.customer(USER, ADA))
                .isNotEqualTo(Caller.customer(USER, GRACE)).isNotEqualTo(Caller.customer(otherUser, ADA))
                .isNotEqualTo(Caller.employee(USER))
                .hasToString("Caller[user=" + USER + ", customer=" + ADA + "]");
        assertThat(Caller.employee(USER)).isEqualTo(Caller.employee(USER)).isNotEqualTo(Caller.employee(otherUser))
                .hasToString("Caller[user=" + USER + ", employee]");
    }
}
