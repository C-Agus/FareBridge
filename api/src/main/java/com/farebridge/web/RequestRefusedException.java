package com.farebridge.web;

import org.springframework.http.HttpStatus;

/** The request is refused for a reason that the client may know. It receives the status, the code and the message. */
public class RequestRefusedException extends RuntimeException {

    private final HttpStatus status;
    private final String code;

    /** @param code see {@link ApiError} */
    public RequestRefusedException(HttpStatus status, String code, String message) {
        super(message);
        this.status = status;
        this.code = code;
    }

    public HttpStatus status() {
        return status;
    }

    public String code() {
        return code;
    }
}
