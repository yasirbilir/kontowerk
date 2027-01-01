package de.kontower.kontower.identity.api;

import de.kontower.kontower.identity.api.request.LoginRequest;
import de.kontower.kontower.identity.api.response.LoginResponse;
import de.kontower.kontower.identity.application.LoginFailedException;
import de.kontower.kontower.identity.application.LoginService;
import de.kontower.kontower.identity.application.TooManyLoginAttemptsException;
import de.kontower.kontower.identity.domain.Email;
import de.kontower.kontower.identity.domain.InvalidRegistrationDataException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** REST entry point for logging in. Translates HTTP to the use-case call; contains no business rules. */
@RestController
@RequestMapping("/login")
public class LoginController {

    private final LoginService loginService;

    public LoginController(LoginService loginService) {
        this.loginService = loginService;
    }

    /**
     * The client is identified by the address of the connection. The header {@code X-Forwarded-For} is
     * not used, because every client can write anything into it.
     */
    @PostMapping
    public LoginResponse login(@Valid @RequestBody LoginRequest request, HttpServletRequest httpRequest) {
        return LoginResponse.from(loginService.login(
                new Email(request.email()), request.password(), httpRequest.getRemoteAddr()));
    }

    /** The address has an invalid format. This says nothing about registered users. */
    @ExceptionHandler(InvalidRegistrationDataException.class)
    ProblemDetail handleInvalidEmail(InvalidRegistrationDataException exception) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, exception.getMessage());
    }

    @ExceptionHandler(LoginFailedException.class)
    ResponseEntity<ProblemDetail> handleLoginFailed(LoginFailedException exception) {
        return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                .header(HttpHeaders.WWW_AUTHENTICATE, "Bearer")
                .body(ProblemDetail.forStatusAndDetail(HttpStatus.UNAUTHORIZED, exception.getMessage()));
    }

    /** {@code Retry-After} is rounded up, so that a client that waits this long is not refused again. */
    @ExceptionHandler(TooManyLoginAttemptsException.class)
    ResponseEntity<ProblemDetail> handleTooManyAttempts(TooManyLoginAttemptsException exception) {
        long seconds = exception.retryAfter().plusMillis(999).toSeconds();
        return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS)
                .header(HttpHeaders.RETRY_AFTER, String.valueOf(seconds))
                .body(ProblemDetail.forStatusAndDetail(HttpStatus.TOO_MANY_REQUESTS, exception.getMessage()));
    }
}
