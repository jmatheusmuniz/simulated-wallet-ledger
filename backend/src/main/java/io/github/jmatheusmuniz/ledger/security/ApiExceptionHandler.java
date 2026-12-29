package io.github.jmatheusmuniz.ledger.security;

import io.github.jmatheusmuniz.ledger.identity.DuplicateHandleException;
import io.github.jmatheusmuniz.ledger.identity.InvalidCredentialsException;
import io.github.jmatheusmuniz.ledger.identity.InvalidRegistrationException;
import io.github.jmatheusmuniz.ledger.identity.RecipientNotFoundException;
import io.github.jmatheusmuniz.ledger.wallet.AccountNotFoundException;
import io.github.jmatheusmuniz.ledger.wallet.IdempotencyConflictException;
import io.github.jmatheusmuniz.ledger.wallet.InsufficientFundsException;
import io.github.jmatheusmuniz.ledger.wallet.InvalidTransferException;
import io.github.jmatheusmuniz.ledger.wallet.TransferNotFoundException;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ProblemDetail;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.MissingRequestHeaderException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

@RestControllerAdvice
public class ApiExceptionHandler {

    private static final HttpStatusCode UNPROCESSABLE_CONTENT = HttpStatusCode.valueOf(422);

    @ExceptionHandler({
            InvalidTransferException.class,
            InvalidRegistrationException.class,
            IllegalArgumentException.class,
            MissingRequestHeaderException.class,
            MethodArgumentTypeMismatchException.class
    })
    ProblemDetail handleBadRequest(Exception ex) {
        return problem(HttpStatus.BAD_REQUEST, ex.getMessage());
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    ProblemDetail handleUnreadableBody() {
        return problem(HttpStatus.BAD_REQUEST, "Malformed request body");
    }

    @ExceptionHandler(InvalidCredentialsException.class)
    ProblemDetail handleInvalidCredentials(InvalidCredentialsException ex) {
        return problem(HttpStatus.UNAUTHORIZED, ex.getMessage());
    }

    @ExceptionHandler({
            AccountNotFoundException.class,
            TransferNotFoundException.class,
            RecipientNotFoundException.class
    })
    ProblemDetail handleNotFound(RuntimeException ex) {
        return problem(HttpStatus.NOT_FOUND, ex.getMessage());
    }

    @ExceptionHandler(DuplicateHandleException.class)
    ProblemDetail handleConflict(DuplicateHandleException ex) {
        return problem(HttpStatus.CONFLICT, ex.getMessage());
    }

    @ExceptionHandler({
            InsufficientFundsException.class,
            IdempotencyConflictException.class
    })
    ProblemDetail handleUnprocessable(RuntimeException ex) {
        return problem(UNPROCESSABLE_CONTENT, ex.getMessage());
    }

    @ExceptionHandler(RateLimitExceededException.class)
    ProblemDetail handleRateLimit(RateLimitExceededException ex) {
        return problem(HttpStatus.TOO_MANY_REQUESTS, ex.getMessage());
    }

    private ProblemDetail problem(HttpStatusCode status, String detail) {
        return ProblemDetail.forStatusAndDetail(status, detail);
    }
}
