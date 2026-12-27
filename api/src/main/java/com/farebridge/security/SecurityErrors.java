package com.farebridge.security;

import com.farebridge.web.ApiError;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.access.AccessDeniedHandler;
import org.springframework.security.web.csrf.CsrfException;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

/** What a request gets when it is refused before it reaches an endpoint: the same format as all errors (NFR-09). */
@Component
class SecurityErrors implements AuthenticationEntryPoint, AccessDeniedHandler {

    private final JsonMapper json;

    SecurityErrors(JsonMapper json) {
        this.json = json;
    }

    /**
     * Nobody is signed in, and the endpoint needs someone. A browser that still sends a session ID was signed in before,
     * and the user should know why that ended (NFR-11).
     */
    @Override
    public void commence(HttpServletRequest request, HttpServletResponse response, AuthenticationException e)
            throws IOException {
        write(response, HttpStatus.UNAUTHORIZED, request.getRequestedSessionId() == null
                ? new ApiError("NOT_SIGNED_IN", "Sign in to continue")
                : new ApiError("SESSION_EXPIRED", "Your session has expired. Sign in again to continue"));
    }

    /** Signed in with the wrong role (ACC-03), or possibly forged by another website (NFR-12). */
    @Override
    public void handle(HttpServletRequest request, HttpServletResponse response, AccessDeniedException e)
            throws IOException {
        write(response, HttpStatus.FORBIDDEN, e instanceof CsrfException
                ? new ApiError("UNVERIFIED_REQUEST", "We couldn't verify this request. Reload the page and try again")
                : new ApiError("FORBIDDEN", "Your account can't do this"));
    }

    private void write(HttpServletResponse response, HttpStatus status, ApiError error) throws IOException {
        response.setStatus(status.value());
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        json.writeValue(response.getOutputStream(), error);
    }
}
