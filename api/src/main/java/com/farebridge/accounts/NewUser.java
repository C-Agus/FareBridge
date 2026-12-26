package com.farebridge.accounts;

/** An account to be saved, with the password as the person typed it. */
public record NewUser(String name, String email, String password, Role role) {

    /** Without the password, because a record is easily logged (NFR-01). */
    @Override
    public String toString() {
        return "NewUser[email=" + email + ", role=" + role + "]";
    }
}
