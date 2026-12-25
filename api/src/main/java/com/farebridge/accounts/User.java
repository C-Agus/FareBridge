package com.farebridge.accounts;

/** A saved account. Its password hash is left out on purpose, so that it can't end up in a reply or a log (NFR-01). */
public record User(long id, String name, String email, Role role) {}
