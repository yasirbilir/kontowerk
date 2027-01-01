package de.kontower.kontower.identity.infrastructure.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.kontower.kontower.identity.application.TooManyLoginAttemptsException;
import de.kontower.kontower.identity.domain.Email;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.Test;

class InMemoryLoginAttemptsTest {

    private static final Email ADA = new Email("ada@example.de");
    private static final String CLIENT = "192.0.2.1";

    private final MovableClock clock = new MovableClock();
    private final InMemoryLoginAttempts attempts = new InMemoryLoginAttempts(clock);

    private void fail(int times, Email email, String client) {
        for (int i = 0; i < times; i++) {
            attempts.begin(email, client);
        }
    }

    private void assertRefused(Email email, String client, Duration retryAfter) {
        assertThatThrownBy(() -> attempts.begin(email, client))
                .isInstanceOfSatisfying(TooManyLoginAttemptsException.class,
                        e -> assertThat(e.retryAfter()).isEqualTo(retryAfter));
    }

    private static Email email(int number) {
        return new Email("user" + number + "@example.de");
    }

    @Test
    void oneClientHasFiveAttemptsForOneAddress() {
        fail(5, ADA, CLIENT);

        assertRefused(ADA, CLIENT, Duration.ofMinutes(15));
        // Others are not affected: the same client with another address, and Ada from another client.
        fail(1, email(1), CLIENT);
        fail(1, ADA, "192.0.2.2");
    }

    @Test
    void limitEndsAfterFifteenMinutesAndRefusedAttemptsDoNotExtendIt() {
        fail(5, ADA, CLIENT);
        clock.move(Duration.ofMinutes(10));
        assertRefused(ADA, CLIENT, Duration.ofMinutes(5));
        clock.move(Duration.ofMinutes(5).minusMillis(1));
        assertRefused(ADA, CLIENT, Duration.ofMillis(1));
        clock.move(Duration.ofMillis(1));

        fail(5, ADA, CLIENT);
        assertRefused(ADA, CLIENT, Duration.ofMinutes(15));
    }

    @Test
    void successForgetsEarlierFailures() {
        fail(5, ADA, CLIENT);
        attempts.succeeded(ADA, CLIENT);

        fail(5, ADA, CLIENT);
        assertRefused(ADA, CLIENT, Duration.ofMinutes(15));
    }

    @Test
    void oneClientCannotTryManyAddresses() {
        for (int i = 0; i < 50; i++) {
            fail(1, email(i), CLIENT);
        }

        assertRefused(email(99), CLIENT, Duration.ofMinutes(15));
        fail(1, email(99), "192.0.2.2");
    }

    /** Otherwise an attacker could reset the limit with an own user. */
    @Test
    void successTakesBackOnlyOneAttemptOfTheClient() {
        for (int i = 0; i < 49; i++) {
            fail(1, email(i), CLIENT);
        }
        fail(1, ADA, CLIENT);
        attempts.succeeded(ADA, CLIENT);

        fail(1, email(98), CLIENT);
        assertRefused(email(99), CLIENT, Duration.ofMinutes(15));
    }

    @Test
    void manyClientsCannotTryOneAddressWithoutLimit() {
        for (int i = 0; i < 50; i++) {
            fail(1, ADA, "198.51.100." + i);
        }

        assertRefused(ADA, "203.0.113.1", Duration.ofMinutes(15));
    }

    @Test
    void successfulLoginsLeaveNothingBehindAndOldCountersAreRemoved() {
        fail(1, ADA, CLIENT);
        attempts.succeeded(ADA, CLIENT);
        assertThat(attempts.size()).isZero();

        fail(1, ADA, CLIENT);
        clock.move(Duration.ofMinutes(15));
        fail(1, email(1), "192.0.2.2");
        assertThat(attempts.size()).isEqualTo(3);
    }

    @Test
    void numberOfCountersIsLimited() {
        InMemoryLoginAttempts small = new InMemoryLoginAttempts(clock, 10);
        for (int i = 0; i < 100; i++) {
            small.begin(email(i), "192.0.2." + i);
        }

        assertThat(small.size()).isEqualTo(10);
    }

    @Test
    void parallelAttemptsCannotExceedTheLimit() throws Exception {
        int accepted = 0;
        try (ExecutorService pool = Executors.newFixedThreadPool(8)) {
            List<Future<Boolean>> results = new ArrayList<>();
            for (int i = 0; i < 40; i++) {
                results.add(pool.submit(() -> {
                    try {
                        attempts.begin(ADA, CLIENT);
                        return true;
                    } catch (TooManyLoginAttemptsException e) {
                        return false;
                    }
                }));
            }
            for (Future<Boolean> result : results) {
                accepted += result.get() ? 1 : 0;
            }
        }

        assertThat(accepted).isEqualTo(5);
    }

    private static final class MovableClock extends Clock {
        private Instant now = Instant.parse("2027-01-01T12:00:00Z");

        void move(Duration duration) {
            now = now.plus(duration);
        }

        @Override
        public Instant instant() {
            return now;
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            throw new UnsupportedOperationException();
        }
    }
}
