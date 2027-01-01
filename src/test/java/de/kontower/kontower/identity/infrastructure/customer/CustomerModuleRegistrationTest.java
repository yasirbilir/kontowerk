package de.kontower.kontower.identity.infrastructure.customer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.kontower.kontower.customer.application.CustomerRepository;
import de.kontower.kontower.customer.domain.Customer;
import de.kontower.kontower.identity.application.CustomerRegistration;
import de.kontower.kontower.identity.domain.InvalidRegistrationDataException;
import java.time.LocalDate;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

@SpringBootTest
class CustomerModuleRegistrationTest {

    @Autowired
    private CustomerRegistration registration;

    @Autowired
    private CustomerRepository customers;

    @Test
    void createsARealCustomer() {
        UUID id = registration.registerCustomer("Ada", "Lovelace", LocalDate.of(1990, 5, 17));

        Customer customer = customers.findById(id).orElseThrow();
        assertThat(customer.firstName()).isEqualTo("Ada");
        assertThat(customer.lastName()).isEqualTo("Lovelace");
        assertThat(customer.dateOfBirth()).isEqualTo(LocalDate.of(1990, 5, 17));
    }

    @Test
    void invalidCustomerDataBecomesAnErrorOfThisModule() {
        assertThatThrownBy(() -> registration.registerCustomer("Ada", "Lovelace", LocalDate.of(1899, 12, 31)))
                .isInstanceOf(InvalidRegistrationDataException.class)
                .hasMessage("dateOfBirth must not be before 1900-01-01");
    }
}
