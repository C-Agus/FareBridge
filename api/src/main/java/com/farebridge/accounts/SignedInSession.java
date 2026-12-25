package com.farebridge.accounts;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import java.util.List;
import java.util.Optional;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.context.HttpRequestResponseHolder;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.stereotype.Component;

/**
 * Connects a session to an account (ACC-02). The session holds only the ID of the account, and the account is read
 * from the database for each request that needs it. So a changed role or a deleted account counts at once (ACC-03).
 */
@Component
public class SignedInSession implements SecurityContextRepository {

    private static final String USER_ID = "userId";

    private final UserRepository users;

    SignedInSession(UserRepository users) {
        this.users = users;
    }

    /**
     * Signs the user in. Always with a new session, so that a session ID that someone else planted in this browser
     * beforehand is worth nothing.
     */
    public static void start(HttpServletRequest request, long userId) {
        end(request);
        request.getSession(true).setAttribute(USER_ID, userId);
    }

    /** Signs the user out, if there is one. The session is deleted, so a copy of its ID is worth nothing either. */
    public static void end(HttpServletRequest request) {
        HttpSession session = request.getSession(false);
        if (session != null) {
            session.invalidate();
        }
    }

    /** Called only when a request needs to know who sent it, so not for a public endpoint. */
    @Override
    @SuppressWarnings("deprecation") // The interface still requires this method, and its replacement calls it.
    public SecurityContext loadContext(HttpRequestResponseHolder holder) {
        SecurityContext context = SecurityContextHolder.createEmptyContext();
        userId(holder.getRequest())
                .flatMap(users::findById)
                .ifPresent(user -> context.setAuthentication(signedIn(user)));
        return context;
    }

    @Override
    public boolean containsContext(HttpServletRequest request) {
        return userId(request).isPresent();
    }

    /** Only for Spring's own ways to sign in, which aren't used. */
    @Override
    public void saveContext(SecurityContext context, HttpServletRequest request, HttpServletResponse response) {
        throw new UnsupportedOperationException("Sign in with SignedInSession.start");
    }

    private static Optional<Long> userId(HttpServletRequest request) {
        return Optional.ofNullable(request.getSession(false)).map(session -> (Long) session.getAttribute(USER_ID));
    }

    private static UsernamePasswordAuthenticationToken signedIn(User user) {
        return UsernamePasswordAuthenticationToken.authenticated(
                user, null, List.of(new SimpleGrantedAuthority("ROLE_" + user.role().name())));
    }
}
