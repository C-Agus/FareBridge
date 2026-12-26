package com.farebridge.accounts;

import com.farebridge.web.BadRequestException;
import com.farebridge.web.RequestRefusedException;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Sign in, sign out, and who is signed in (ACC-02). */
@RestController
class SessionController {

    private final UserRepository users;
    private final SignInLimiter signInLimiter;

    SessionController(UserRepository users, SignInLimiter signInLimiter) {
        this.users = users;
        this.signInLimiter = signInLimiter;
    }

    record SignIn(String email, String password) {

        /** Without the password, because Spring logs request bodies when debugging (NFR-01). */
        @Override
        public String toString() {
            return "SignIn[email=" + email + "]";
        }
    }

    @PostMapping("/api/session")
    Account signIn(@RequestBody SignIn signIn, HttpServletRequest request) {
        if (signIn.email() == null || signIn.password() == null) {
            throw new BadRequestException("Signing in needs an email address and a password");
        }
        long attempt = signInLimiter.start(signIn.email());
        User user = users.findByCredentials(signIn.email(), signIn.password())
                .orElseThrow(() -> new RequestRefusedException(
                        HttpStatus.UNAUTHORIZED, "WRONG_CREDENTIALS", "Email or password is incorrect"));
        signInLimiter.succeeded(signIn.email(), attempt);
        SignedInSession.start(request, user);
        return Account.of(user);
    }

    /** The web client asks this when it loads. A guest gets a 401, like on every other protected endpoint. */
    @GetMapping("/api/session")
    Account current(@AuthenticationPrincipal User user) {
        return Account.of(user);
    }

    @DeleteMapping("/api/session")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void signOut(HttpServletRequest request) {
        SignedInSession.end(request);
    }
}
