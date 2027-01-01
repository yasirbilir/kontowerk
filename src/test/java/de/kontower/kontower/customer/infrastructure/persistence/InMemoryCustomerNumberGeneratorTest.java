package de.kontower.kontower.customer.infrastructure.persistence;

import static org.assertj.core.api.Assertions.assertThat;

import de.kontower.kontower.customer.domain.CustomerNumber;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.Test;

class InMemoryCustomerNumberGeneratorTest {

    private final InMemoryCustomerNumberGenerator generator = new InMemoryCustomerNumberGenerator();

    @Test
    void countsUpFromTheFirstTenDigitNumber() {
        assertThat(generator.next().value()).isEqualTo("1000000000");
        assertThat(generator.next().value()).isEqualTo("1000000001");
    }

    @Test
    void concurrentCallersNeverGetTheSameNumber() throws Exception {
        int threads = 8;
        int callsPerThread = 1_000;
        Set<CustomerNumber> distinct = ConcurrentHashMap.newKeySet();

        try (ExecutorService pool = Executors.newFixedThreadPool(threads)) {
            List<Future<?>> results = new ArrayList<>();
            for (int t = 0; t < threads; t++) {
                results.add(pool.submit(() -> {
                    for (int i = 0; i < callsPerThread; i++) {
                        distinct.add(generator.next());
                    }
                }));
            }
            for (Future<?> result : results) {
                result.get();
            }
        }

        assertThat(distinct).hasSize(threads * callsPerThread);
    }
}
