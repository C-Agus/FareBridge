package com.farebridge.web;

import org.springframework.http.HttpStatus;

/** The request can't be answered as sent. The client receives the code and the message, with status 400. */
public class BadRequestException extends RequestRefusedException {

    /** For bad input that needs no code of its own. */
    public BadRequestException(String message) {
        this("BAD_REQUEST", message);
    }

    /** @param code see {@link ApiError} */
    public BadRequestException(String code, String message) {
        super(HttpStatus.BAD_REQUEST, code, message);
    }
}
