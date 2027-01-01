package de.kontower.kontower.identity.infrastructure.customer;

import static org.assertj.core.api.Assertions.assertThat;

import de.kontower.kontower.customer.application.CreateCustomerService;
import de.kontower.kontower.customer.application.CustomerRepository;
import de.kontower.kontower.customer.application.GetCustomerService;
import de.kontower.kontower.support.customer.TestCustomers;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

@SpringBootTest
class CustomerModuleStatusCheckTest {

    @Autowired
    private GetCustomerService getCustomerService;

    @Autowired
    private CreateCustomerService createCustomerService;

    @Autowired
    private CustomerRepository customerRepository;

    @Test
    void onlyAnExistingActiveCustomerIsActive() {
        CustomerModuleStatusCheck check = new CustomerModuleStatusCheck(getCustomerService);

        assertThat(check.isActiveCustomer(TestCustomers.newCustomer(createCustomerService))).isTrue();
        assertThat(check.isActiveCustomer(
                TestCustomers.newBlockedCustomer(createCustomerService, customerRepository))).isFalse();
        assertThat(check.isActiveCustomer(UUID.randomUUID())).isFalse();
    }
}
