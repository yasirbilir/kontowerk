package de.kontower.kontower.shared.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

import java.util.UUID;
import org.junit.jupiter.api.Test;

class CallerTest {

    private static final UUID ADA = UUID.randomUUID();
    private static final UUID GRACE = UUID.randomUUID();

    @Test
    void customerMayAccessOnlyTheirOwnData() {
        Caller ada = Caller.customer(ADA);

        assertThat(ada.isCustomer(ADA)).isTrue();
        assertThat(ada.mayAccess(ADA)).isTrue();
        assertThat(ada.isCustomer(GRACE)).isFalse();
        assertThat(ada.mayAccess(GRACE)).isFalse();
    }

    @Test
    void employeeMayAccessEverybodyButIsNoCustomer() {
        assertThat(Caller.employee().mayAccess(ADA)).isTrue();
        assertThat(Caller.employee().isCustomer(ADA)).isFalse();
    }

    /** Otherwise a missing id would silently make somebody an employee. */
    @Test
    void customerWithoutIdIsRejected() {
        assertThatNullPointerException().isThrownBy(() -> Caller.customer(null));
        assertThatNullPointerException().isThrownBy(() -> Caller.employee().mayAccess(null));
    }

    @Test
    void equalsAndToString() {
        assertThat(Caller.customer(ADA)).isEqualTo(Caller.customer(ADA)).hasSameHashCodeAs(Caller.customer(ADA))
                .isNotEqualTo(Caller.customer(GRACE)).isNotEqualTo(Caller.employee())
                .hasToString("Caller[customer=" + ADA + "]");
        assertThat(Caller.employee()).hasToString("Caller[employee]");
    }
}
