package com.farebridge.web;

import org.springframework.http.HttpStatusCode;
import org.springframework.http.HttpStatus;

/**
 * The body of every error response (NFR-09).
 *
 * @param code for programs, such as SAME_STOP. An error without a code of its own has the name of its HTTP
 *     status, such as NOT_FOUND.
 * @param message for people. Never contains a stack trace, SQL or the text of an unexpected exception.
 */
public record ApiError(String code, String message) {

    /** The error for a status that needs no more explanation. */
    static ApiError of(HttpStatusCode status) {
        HttpStatus known = HttpStatus.resolve(status.value());
        String code = known == null ? "HTTP_" + status.value() : known.name();
        return new ApiError(code, switch (status.value()) {
            case 400 -> "The request isn't valid";
            case 404 -> "There is nothing at this address";
            case 405 -> "This address doesn't support that HTTP method";
            default -> status.is5xxServerError()
                    ? "Something went wrong on our side. Please try again later"
                    : "The request can't be handled";
        });
    }
}
