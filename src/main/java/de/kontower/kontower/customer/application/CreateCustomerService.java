package de.kontower.kontower.customer.application;

import de.kontower.kontower.customer.domain.Customer;
import de.kontower.kontower.customer.domain.InvalidCustomerDataException;
import de.kontower.kontower.shared.application.TransactionRunner;
import java.time.Clock;
import java.time.LocalDate;
import java.util.Objects;
import java.util.UUID;

/**
 * Use case: register a new customer with a system-generated id and customer number, in one
 * read-write transaction of the {@link TransactionRunner}.
 * <p>
 * The {@link CustomerNumberGenerator} never returns a number twice. The repository also rejects a
 * number that is already assigned, as a second line of defence.
 */
public class CreateCustomerService {

    private final CustomerRepository customerRepository;
    private final CustomerNumberGenerator customerNumberGenerator;
    private final TransactionRunner transactionRunner;
    private final Clock clock;

    /** @param clock its time zone decides which date is "today" when the date of birth is checked */
    public CreateCustomerService(CustomerRepository customerRepository,
            CustomerNumberGenerator customerNumberGenerator, TransactionRunner transactionRunner, Clock clock) {
        this.customerRepository = Objects.requireNonNull(customerRepository, "customerRepository must not be null");
        this.customerNumberGenerator =
                Objects.requireNonNull(customerNumberGenerator, "customerNumberGenerator must not be null");
        this.transactionRunner = Objects.requireNonNull(transactionRunner, "transactionRunner must not be null");
        this.clock = Objects.requireNonNull(clock, "clock must not be null");
    }

    /**
     * Registers a new {@code ACTIVE} customer; see {@link Customer#register} for the rules.
     *
     * @throws NullPointerException         if an argument is null
     * @throws InvalidCustomerDataException if a name or the date of birth is invalid
     * @throws IllegalStateException        if the generated customer number is already assigned
     */
    public Customer createCustomer(String firstName, String lastName, LocalDate dateOfBirth) {
        Objects.requireNonNull(firstName, "firstName must not be null");
        Objects.requireNonNull(lastName, "lastName must not be null");
        Objects.requireNonNull(dateOfBirth, "dateOfBirth must not be null");

        return transactionRunner.inTransaction(() -> {
            Customer customer = Customer.register(UUID.randomUUID(), customerNumberGenerator.next(),
                    firstName, lastName, dateOfBirth, LocalDate.now(clock));
            customerRepository.save(customer);
            return customer;
        });
    }
}
