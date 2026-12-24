package com.farebridge.web;

/** The request can't be answered as sent. The client receives the code and the message, with status 400. */
public class BadRequestException extends RuntimeException {

    private final String code;

    /** For bad input that needs no code of its own. */
    public BadRequestException(String message) {
        this("BAD_REQUEST", message);
    }

    /** @param code see {@link ApiError} */
    public BadRequestException(String code, String message) {
        super(message);
        this.code = code;
    }

    public String code() {
        return code;
    }
}
