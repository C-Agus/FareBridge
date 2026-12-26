package com.farebridge.accounts;

import com.farebridge.web.RequestRefusedException;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Registration (ACC-01). */
@RestController
class AccountController {

    private final UserRepository users;

    AccountController(UserRepository users) {
        this.users = users;
    }

    record Registration(String name, String email, String password) {

        /** Without the password, because Spring logs request bodies when debugging (NFR-01). */
        @Override
        public String toString() {
            return "Registration[email=" + email + "]";
        }
    }

    /** Creates a rider's account and signs the rider in. No other kind of account can be made here (ACC-03). */
    @PostMapping("/api/accounts")
    @ResponseStatus(HttpStatus.CREATED)
    Account register(@RequestBody Registration registration, HttpServletRequest request) {
        User user = users.save(new NewUser(
                        registration.name(), registration.email(), registration.password(), Role.RIDER))
                .orElseThrow(() -> new RequestRefusedException(
                        HttpStatus.CONFLICT,
                        "ACCOUNT_NOT_CREATED",
                        "We can't create an account with these details. If you already have one, sign in"));
        SignedInSession.start(request, user.id());
        return Account.of(user);
    }
}
