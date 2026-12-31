package com.vekivo.common;

import java.time.Instant;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

/**
 * Logs every handled error: 4xx at WARN with a reason, 5xx at ERROR with the stack trace.
 * Reasons never echo request values; Spring's own exception messages can, so they are not logged for 4xx.
 */
@RestControllerAdvice
public class ApiExceptionHandler extends ResponseEntityExceptionHandler {
    private static final Logger LOG = LoggerFactory.getLogger(ApiExceptionHandler.class);

    @ExceptionHandler(ResponseStatusException.class)
    ResponseEntity<Object> handleStatus(ResponseStatusException exception) {
        return response(exception.getStatusCode(), exception.getReason(), exception.getReason(), exception);
    }

    @Override
    protected ResponseEntity<Object> handleMethodArgumentNotValid(MethodArgumentNotValidException exception,
            HttpHeaders headers, HttpStatusCode status, WebRequest request) {
        FieldError error = exception.getBindingResult().getFieldErrors().stream().findFirst().orElse(null);
        // Cross-field rules (@AssertTrue) already read as a full sentence; don't prefix them with the field name.
        String message = error == null ? "Invalid request" : "AssertTrue".equals(error.getCode())
                ? error.getDefaultMessage()
                : error.getField() + ": " + error.getDefaultMessage();
        // Field and constraint only: a type-mismatch default message contains the rejected value.
        String reason = error == null ? "Invalid request" : error.getField() + ": " + error.getCode();
        return response(HttpStatus.BAD_REQUEST, message, reason, exception);
    }

    @ExceptionHandler(DataIntegrityViolationException.class)
    ResponseEntity<Object> handleConflict(DataIntegrityViolationException exception) {
        String message = "The request conflicts with an existing record";
        return response(HttpStatus.CONFLICT, message, message, exception);
    }

    @ExceptionHandler(AccessDeniedException.class)
    ResponseEntity<Object> handleDenied(AccessDeniedException exception) {
        String message = "You do not have permission to perform this action";
        return response(HttpStatus.FORBIDDEN, message, message, exception);
    }

    @ExceptionHandler(Exception.class)
    ResponseEntity<Object> handleUnexpected(Exception exception) {
        return response(HttpStatus.INTERNAL_SERVER_ERROR, "Something went wrong", "unexpected error", exception);
    }

    /** Spring's own errors (bad parameter type, unknown route, wrong method, ...) keep their status. */
    @Override
    protected ResponseEntity<Object> handleExceptionInternal(Exception exception, Object body, HttpHeaders headers,
            HttpStatusCode status, WebRequest request) {
        HttpStatus known = HttpStatus.resolve(status.value());
        ResponseEntity<Object> result = response(status, known == null ? null : known.getReasonPhrase(),
                exception.getClass().getSimpleName(), exception);
        return ResponseEntity.status(status).headers(headers).body(result.getBody());
    }

    private ResponseEntity<Object> response(HttpStatusCode status, String message, String reason,
                                            Exception exception) {
        if (status.is5xxServerError()) {
            LOG.atError().addKeyValue("status", status.value()).addKeyValue("reason", reason).setCause(exception)
                    .log("error status={} reason={}", status.value(), reason);
        } else {
            LOG.atWarn().addKeyValue("status", status.value()).addKeyValue("reason", reason)
                    .log("error status={} reason={}", status.value(), reason);
        }
        return ResponseEntity.status(status).body(Map.of("timestamp", Instant.now(), "status", status.value(),
                "message", message == null ? "Request failed" : message));
    }
}
