package de.kontower.kontower.shared.exception;

import de.kontower.kontower.shared.application.ConcurrencyConflictException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/**
 * Maps exceptions that every module can throw to problem details. Exceptions of a single module are
 * handled in that module's controller, so that {@code shared} never depends on a module.
 * <p>
 * Deliberately does not extend {@code ResponseEntityExceptionHandler}: Spring Boot's own handler for
 * {@code spring.mvc.problemdetails.enabled} would then back off. There is also no handler for
 * {@code Exception}, which could change the responses for Spring MVC errors and unexpected failures.
 */
@RestControllerAdvice
public class GlobalExceptionHandler {

    /** Maps a conflict with a concurrent request to a 409 problem detail; nothing was stored. */
    @ExceptionHandler(ConcurrencyConflictException.class)
    ProblemDetail handleConcurrencyConflict() {
        return ProblemDetail.forStatusAndDetail(
                HttpStatus.CONFLICT, "The account was changed by another request. Please retry.");
    }
}
