package de.kontower.kontower.customer.api;

import de.kontower.kontower.customer.api.request.CreateCustomerRequest;
import de.kontower.kontower.customer.api.response.CustomerResponse;
import de.kontower.kontower.customer.application.CreateCustomerService;
import de.kontower.kontower.customer.application.CustomerNotFoundException;
import de.kontower.kontower.customer.application.GetCustomerService;
import de.kontower.kontower.customer.domain.Customer;
import de.kontower.kontower.customer.domain.InvalidCustomerDataException;
import de.kontower.kontower.shared.application.Caller;
import jakarta.validation.Valid;
import java.net.URI;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * REST entry point of the customer module. Translates HTTP to use-case calls; contains no business rules.
 * Employees create customers; somebody without a login registers with {@code POST /registrations}.
 */
@RestController
@RequestMapping("/customers")
public class CustomerController {

    private final CreateCustomerService createCustomerService;
    private final GetCustomerService getCustomerService;

    public CustomerController(CreateCustomerService createCustomerService, GetCustomerService getCustomerService) {
        this.createCustomerService = createCustomerService;
        this.getCustomerService = getCustomerService;
    }

    @PostMapping
    @PreAuthorize("hasRole('EMPLOYEE')")
    public ResponseEntity<CustomerResponse> createCustomer(@Valid @RequestBody CreateCustomerRequest request) {
        Customer customer = createCustomerService.createCustomer(
                request.firstName(), request.lastName(), request.dateOfBirth());
        return ResponseEntity.created(URI.create("/customers/" + customer.id()))
                .body(CustomerResponse.from(customer));
    }

    @GetMapping("/{customerId}")
    public ResponseEntity<CustomerResponse> getCustomer(
            @AuthenticationPrincipal Caller caller, @PathVariable UUID customerId) {
        return ResponseEntity.ok(CustomerResponse.from(getCustomerService.getCustomer(caller, customerId)));
    }

    /** Maps the use case's "not found" outcome to a 404 problem detail; scoped to this controller. */
    @ExceptionHandler(CustomerNotFoundException.class)
    ProblemDetail handleCustomerNotFound(CustomerNotFoundException exception) {
        return ProblemDetail.forStatusAndDetail(
                HttpStatus.NOT_FOUND, "Customer " + exception.customerId() + " was not found");
    }

    /** Input rules that only the domain checks; 400 like every other invalid field. */
    @ExceptionHandler(InvalidCustomerDataException.class)
    ProblemDetail handleInvalidCustomerData(InvalidCustomerDataException exception) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, exception.getMessage());
    }
}
