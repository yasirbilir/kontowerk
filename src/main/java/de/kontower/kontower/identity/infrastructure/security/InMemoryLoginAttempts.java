package de.kontower.kontower.identity.infrastructure.security;

import de.kontower.kontower.identity.application.LoginAttempts;
import de.kontower.kontower.identity.application.TooManyLoginAttemptsException;
import de.kontower.kontower.identity.domain.Email;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * {@link LoginAttempts} in memory, used in every profile. Three limits of failed attempts, each for
 * {@link #WINDOW} from the first one:
 * <ul>
 *   <li>one client with one email address: guessing a password</li>
 *   <li>one client with any address: trying one password for many users</li>
 *   <li>one email address from any client: an attack spread over many clients</li>
 * </ul>
 * The counters are lost on restart and are not shared between several instances of the application.
 * Their number is limited, so that they cannot fill the memory; the oldest are forgotten first.
 */
public class InMemoryLoginAttempts implements LoginAttempts {

    static final Duration WINDOW = Duration.ofMinutes(15);
    static final int MAX_PER_CLIENT_AND_EMAIL = 5;
    static final int MAX_PER_CLIENT = 50;
    static final int MAX_PER_EMAIL = 50;
    private static final int MAX_COUNTERS = 100_000;

    private final Clock clock;
    private final int maxCounters;
    /** In the order in which the windows started, so the first ones expire first. */
    private final Map<Key, Counter> counters = new LinkedHashMap<>();

    public InMemoryLoginAttempts(Clock clock) {
        this(clock, MAX_COUNTERS);
    }

    InMemoryLoginAttempts(Clock clock, int maxCounters) {
        this.clock = Objects.requireNonNull(clock, "clock must not be null");
        this.maxCounters = maxCounters;
    }

    @Override
    public synchronized void begin(Email email, String clientAddress) {
        Instant now = clock.instant();
        removeExpired(now);

        List<Key> keys = keys(email, clientAddress);
        keys.stream()
                .filter(key -> counters.containsKey(key) && counters.get(key).failed >= key.limit)
                .map(key -> Duration.between(now, counters.get(key).expiresAt))
                .max(Duration::compareTo)
                .ifPresent(wait -> {
                    throw new TooManyLoginAttemptsException(wait);
                });

        for (Key key : keys) {
            counters.computeIfAbsent(key, k -> new Counter(now.plus(WINDOW))).failed++;
        }
        removeOldestAboveTheMaximum();
    }

    @Override
    public synchronized void succeeded(Email email, String clientAddress) {
        List<Key> keys = keys(email, clientAddress);
        counters.remove(keys.getFirst());
        for (Key key : keys.subList(1, keys.size())) {
            counters.computeIfPresent(key, (k, counter) -> --counter.failed <= 0 ? null : counter);
        }
    }

    synchronized int size() {
        return counters.size();
    }

    private static List<Key> keys(Email email, String clientAddress) {
        return List.of(
                new Key(email, clientAddress, MAX_PER_CLIENT_AND_EMAIL),
                new Key(null, clientAddress, MAX_PER_CLIENT),
                new Key(email, null, MAX_PER_EMAIL));
    }

    private void removeExpired(Instant now) {
        Iterator<Counter> oldestFirst = counters.values().iterator();
        while (oldestFirst.hasNext() && !oldestFirst.next().expiresAt.isAfter(now)) {
            oldestFirst.remove();
        }
    }

    private void removeOldestAboveTheMaximum() {
        Iterator<Counter> oldestFirst = counters.values().iterator();
        while (counters.size() > maxCounters) {
            oldestFirst.next();
            oldestFirst.remove();
        }
    }

    private record Key(Email email, String clientAddress, int limit) {
    }

    private static final class Counter {
        private final Instant expiresAt;
        private int failed;

        private Counter(Instant expiresAt) {
            this.expiresAt = expiresAt;
        }
    }
}
