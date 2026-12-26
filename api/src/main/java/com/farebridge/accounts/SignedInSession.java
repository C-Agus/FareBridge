package com.farebridge.accounts;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import java.time.Instant;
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
 * Connects a session to an account (ACC-02). The account is read from the database for each request that needs
 * it, and the session holds its ID and the role that it had when the user signed in. A session ends at once if the account
 * is deleted or its role changes (ACC-03). With a new role, the user signs in again and gets that role's time limits.
 */
@Component
public class SignedInSession implements SecurityContextRepository {

    private static final String USER_ID = "userId";
    private static final String ROLE = "role";

    private final UserRepository users;

    SignedInSession(UserRepository users) {
        this.users = users;
    }

    /**
     * Signs the user in. Always with a new session, so that a session ID that someone else planted in this browser
     * beforehand is worth nothing.
     */
    public static void start(HttpServletRequest request, User user) {
        end(request);
        HttpSession session = request.getSession(true);
        session.setAttribute(USER_ID, user.id());
        session.setAttribute(ROLE, user.role().name());
        // Spring Session ends a session that isn't used for this long (NFR-11).
        session.setMaxInactiveInterval((int) user.role().longestUnused().toSeconds());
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
        HttpSession session = holder.getRequest().getSession(false);
        userId(holder.getRequest())
                .flatMap(users::findById)
                .filter(user -> user.role().name().equals(session.getAttribute(ROLE)))
                .filter(user -> !isTooOld(session, user.role()))
                .ifPresent(user -> context.setAuthentication(signedIn(user)));
        return context;
    }

    /** Spring Session has no limit for a session that is used all the time, so this is ours (NFR-11). */
    private static boolean isTooOld(HttpSession session, Role role) {
        Instant start = Instant.ofEpochMilli(session.getCreationTime());
        return !Instant.now().isBefore(start.plus(role.longestSession()));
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
