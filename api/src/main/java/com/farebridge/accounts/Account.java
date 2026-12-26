package com.farebridge.accounts;

/** What the web client gets to know about the person who is signed in (ACC-02). */
record Account(String name, String email, Role role) {

    static Account of(User user) {
        return new Account(user.name(), user.email(), user.role());
    }
}
