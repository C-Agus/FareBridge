package com.farebridge.security;

import jakarta.servlet.http.HttpServletRequest;
import java.util.List;
import java.util.regex.Pattern;
import org.springframework.session.web.http.DefaultCookieSerializer;
import org.springframework.stereotype.Component;

/**
 * Reads and writes the session cookie (ACC-02). By default scripts can't read it, and other websites' forms don't send
 * it ({@code HttpOnly} and {@code SameSite=Lax}).
 */
@Component
class SessionCookie extends DefaultCookieSerializer {

    /** What Spring Session makes. */
    private static final Pattern SESSION_ID = Pattern.compile("\\p{XDigit}{8}(-\\p{XDigit}{4}){3}-\\p{XDigit}{12}");

    /** Skips anything else, as if there were no cookie. PostgreSQL can't look up every text that a client could send. */
    @Override
    public List<String> readCookieValues(HttpServletRequest request) {
        return super.readCookieValues(request).stream()
                .filter(id -> SESSION_ID.matcher(id).matches())
                .toList();
    }
}
