package de.kontower.kontower.identity.infrastructure.customer;

import de.kontower.kontower.customer.application.CustomerNotFoundException;
import de.kontower.kontower.customer.application.GetCustomerService;
import de.kontower.kontower.customer.domain.CustomerStatus;
import de.kontower.kontower.identity.application.CustomerStatusCheck;
import java.util.Objects;
import java.util.UUID;

/**
 * {@link CustomerStatusCheck} backed by the customer module in the same application. It calls that
 * module's use case, never its repository or table.
 */
public class CustomerModuleStatusCheck implements CustomerStatusCheck {

    private final GetCustomerService getCustomerService;

    public CustomerModuleStatusCheck(GetCustomerService getCustomerService) {
        this.getCustomerService = Objects.requireNonNull(getCustomerService, "getCustomerService must not be null");
    }

    @Override
    public boolean isActiveCustomer(UUID customerId) {
        try {
            return getCustomerService.getCustomer(customerId).status() == CustomerStatus.ACTIVE;
        } catch (CustomerNotFoundException e) {
            return false;
        }
    }
}
