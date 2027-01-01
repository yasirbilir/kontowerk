package de.kontower.kontower.account.infrastructure.customer;

import de.kontower.kontower.account.application.CustomerDirectory;
import de.kontower.kontower.customer.application.CustomerNotFoundException;
import de.kontower.kontower.customer.application.GetCustomerService;
import de.kontower.kontower.customer.domain.CustomerStatus;
import java.util.Objects;
import java.util.UUID;

/**
 * {@link CustomerDirectory} backed by the customer module in the same application.
 * <p>
 * It calls that module's use case, never its repository or table, so it works the same way in every
 * profile. The use case joins the transaction of the caller.
 */
public class CustomerModuleDirectory implements CustomerDirectory {

    private final GetCustomerService getCustomerService;

    public CustomerModuleDirectory(GetCustomerService getCustomerService) {
        this.getCustomerService = Objects.requireNonNull(getCustomerService, "getCustomerService must not be null");
    }

    @Override
    public boolean isActiveCustomer(UUID customerId) {
        Objects.requireNonNull(customerId, "customerId must not be null");
        try {
            return getCustomerService.getCustomer(customerId).status() == CustomerStatus.ACTIVE;
        } catch (CustomerNotFoundException e) {
            return false;
        }
    }
}
