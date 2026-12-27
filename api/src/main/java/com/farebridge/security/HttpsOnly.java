package com.farebridge.security;

import com.farebridge.web.ApiError;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Refuses requests over plain HTTP, before anything else sees them (NFR-13). HTTPS ends at the proxy of the host, so
 * {@code isSecure()} is what the proxy says in {@code X-Forwarded-Proto}. Tomcat only believes a proxy in a private network.
 *
 * <p>It doesn't redirect to HTTPS, as the web client's server does for pages: a program that sends passwords over plain
 * HTTP would then seem to work, and nobody would notice.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
class HttpsOnly extends OncePerRequestFilter {

    private final boolean allowHttp;
    private final SecurityErrors errors;

    HttpsOnly(@Value("${farebridge.allow-http}") boolean allowHttp, SecurityErrors errors) {
        this.allowHttp = allowHttp;
        this.errors = errors;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        if (allowHttp || request.isSecure()) {
            chain.doFilter(request, response);
        } else {
            errors.write(response, HttpStatus.FORBIDDEN, new ApiError("HTTPS_REQUIRED", "Use HTTPS for this address"));
        }
    }
}
