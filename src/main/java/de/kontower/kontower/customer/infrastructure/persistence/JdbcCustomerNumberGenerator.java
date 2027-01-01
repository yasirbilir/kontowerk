package de.kontower.kontower.customer.infrastructure.persistence;

import de.kontower.kontower.customer.application.CustomerNumberGenerator;
import de.kontower.kontower.customer.domain.CustomerNumber;
import java.util.Objects;
import org.springframework.jdbc.core.simple.JdbcClient;

/**
 * {@link CustomerNumberGenerator} backed by the PostgreSQL sequence {@code customer_number_seq}
 * (Flyway migration {@code V4__create_customer_table.sql}).
 * <p>
 * {@code nextval} is atomic across threads, application instances and restarts. It is not
 * transactional, so a failed registration leaves a gap. The range of the sequence contains only
 * 10-digit values.
 */
class JdbcCustomerNumberGenerator implements CustomerNumberGenerator {

    private final JdbcClient jdbc;

    JdbcCustomerNumberGenerator(JdbcClient jdbc) {
        this.jdbc = Objects.requireNonNull(jdbc, "jdbc must not be null");
    }

    @Override
    public CustomerNumber next() {
        long value = jdbc.sql("SELECT nextval('customer_number_seq')").query(Long.class).single();
        return CustomerNumber.of(Long.toString(value));
    }
}
