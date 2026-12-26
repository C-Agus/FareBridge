package com.farebridge.web;

import com.farebridge.validation.ValidationException;
import org.apache.tomcat.util.http.InvalidParameterException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.TypeMismatchException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.multipart.MultipartException;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

/**
 * Turns every exception into an {@link ApiError} (NFR-09). Spring's own exceptions, such as a missing
 * parameter or an unknown address, go through {@link #handleExceptionInternal} too.
 */
@RestControllerAdvice
class ApiErrorHandler extends ResponseEntityExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(ApiErrorHandler.class);

    @ExceptionHandler
    ResponseEntity<Object> handleRefused(RequestRefusedException e, WebRequest request) {
        ApiError error = new ApiError(e.code(), e.getMessage());
        return handleExceptionInternal(e, error, new HttpHeaders(), e.status(), request);
    }

    /** Input that breaks a rule, so nothing was saved. The message lists every problem. */
    @ExceptionHandler
    ResponseEntity<Object> handleInvalid(ValidationException e, WebRequest request) {
        ApiError error = new ApiError("VALIDATION_FAILED", e.getMessage());
        return handleExceptionInternal(e, error, new HttpHeaders(), HttpStatus.BAD_REQUEST, request);
    }

    /** A request that Tomcat or Spring can't decode, such as a broken %-code. The client's mistake, not ours. */
    @ExceptionHandler({InvalidParameterException.class, MultipartException.class})
    ResponseEntity<Object> handleUnreadable(Exception e, WebRequest request) {
        return handleExceptionInternal(e, null, new HttpHeaders(), HttpStatus.BAD_REQUEST, request);
    }

    /** Anything not expected. The details go to the log and never to the client. */
    @ExceptionHandler
    ResponseEntity<Object> handleUnexpected(Exception e, WebRequest request) {
        return handleExceptionInternal(e, null, new HttpHeaders(), HttpStatus.INTERNAL_SERVER_ERROR, request);
    }

    @Override
    protected ResponseEntity<Object> handleMissingServletRequestParameter(
            MissingServletRequestParameterException e, HttpHeaders headers, HttpStatusCode status, WebRequest request) {
        ApiError error = new ApiError("BAD_REQUEST", "The parameter '" + e.getParameterName() + "' is missing");
        return handleExceptionInternal(e, error, headers, status, request);
    }

    @Override
    protected ResponseEntity<Object> handleTypeMismatch(
            TypeMismatchException e, HttpHeaders headers, HttpStatusCode status, WebRequest request) {
        ApiError error = e instanceof MethodArgumentTypeMismatchException mismatch
                ? new ApiError("BAD_REQUEST", "The parameter '" + mismatch.getName() + "' isn't valid")
                : null;
        return handleExceptionInternal(e, error, headers, status, request);
    }

    /** Every error ends up here. Without a body of ours, Spring would add its own format. */
    @Override
    protected ResponseEntity<Object> handleExceptionInternal(
            Exception e, Object body, HttpHeaders headers, HttpStatusCode status, WebRequest request) {
        if (status.is5xxServerError()) {
            log.error("A request failed unexpectedly", e);
        }
        HttpHeaders jsonHeaders = new HttpHeaders();
        jsonHeaders.putAll(headers);
        // Set here, so that the error is JSON even if the client asked for something else.
        jsonHeaders.setContentType(MediaType.APPLICATION_JSON);
        return super.handleExceptionInternal(
                e, body instanceof ApiError ? body : ApiError.of(status), jsonHeaders, status, request);
    }
}
