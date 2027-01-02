package de.kontower.kontower.support.identity;

import de.kontower.kontower.shared.application.Caller;
import java.util.UUID;

/** Callers for tests in which it does not matter which user it is. These users do not exist. */
public final class TestCallers {

    private TestCallers() {
    }

    public static Caller employee() {
        return Caller.employee(UUID.randomUUID());
    }

    public static Caller customer(UUID customerId) {
        return Caller.customer(UUID.randomUUID(), customerId);
    }
}
