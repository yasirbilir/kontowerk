package de.kontower.kontower.identity.api;

import de.kontower.kontower.identity.api.request.RegistrationRequest;
import de.kontower.kontower.identity.api.response.RegistrationResponse;
import de.kontower.kontower.identity.application.EmailAlreadyUsedException;
import de.kontower.kontower.identity.application.RegisterCustomerUserService;
import de.kontower.kontower.identity.domain.Email;
import de.kontower.kontower.identity.domain.InvalidRegistrationDataException;
import de.kontower.kontower.identity.domain.RawPassword;
import de.kontower.kontower.identity.domain.User;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * REST entry point of the identity module: self-registration. Translates HTTP to use-case calls;
 * contains no business rules.
 */
@RestController
@RequestMapping("/registrations")
public class RegistrationController {

    private final RegisterCustomerUserService registerCustomerUserService;

    public RegistrationController(RegisterCustomerUserService registerCustomerUserService) {
        this.registerCustomerUserService = registerCustomerUserService;
    }

    /** There is no {@code Location} header, because no endpoint returns a user yet. */
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public RegistrationResponse register(@Valid @RequestBody RegistrationRequest request) {
        User user = registerCustomerUserService.register(new Email(request.email()),
                new RawPassword(request.password()), request.firstName(), request.lastName(), request.dateOfBirth());
        return RegistrationResponse.from(user);
    }

    /** Input rules that only the domain checks; 400 like every other invalid field. */
    @ExceptionHandler(InvalidRegistrationDataException.class)
    ProblemDetail handleInvalidRegistrationData(InvalidRegistrationDataException exception) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, exception.getMessage());
    }

    /** 422 and not 409, which means "can be retried" in this API. */
    @ExceptionHandler(EmailAlreadyUsedException.class)
    ProblemDetail handleEmailAlreadyUsed(EmailAlreadyUsedException exception) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.UNPROCESSABLE_CONTENT, exception.getMessage());
    }
}
