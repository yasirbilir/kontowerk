package de.kontower.kontower.customer.infrastructure.persistence;

import de.kontower.kontower.customer.application.CustomerNumberGenerator;
import de.kontower.kontower.customer.domain.CustomerNumber;
import java.util.concurrent.atomic.AtomicLong;

/**
 * In-memory {@link CustomerNumberGenerator} for development and tests: counts up from
 * {@value #FIRST_NUMBER}, like the PostgreSQL sequence.
 * <p>
 * Unique only within one JVM and until a restart, just like the customers of this profile. It is
 * deliberately not rolled back: a number is never handed out twice, also not after a failure.
 */
public class InMemoryCustomerNumberGenerator implements CustomerNumberGenerator {

    static final long FIRST_NUMBER = 1_000_000_000L;

    private final AtomicLong next = new AtomicLong(FIRST_NUMBER);

    @Override
    public CustomerNumber next() {
        return CustomerNumber.of(Long.toString(next.getAndIncrement()));
    }
}
