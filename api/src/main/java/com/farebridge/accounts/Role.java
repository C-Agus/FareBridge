package com.farebridge.accounts;

import java.time.Duration;

/**
 * What an account may do (ACC-03), and how long its sessions last (NFR-11). Each account has exactly one. The database
 * has the same list: users_role_known.
 */
public enum Role {
    /** Long enough to show a ticket at the stop without signing in again. */
    RIDER(Duration.ofDays(7), Duration.ofDays(30)),
    /** Shorter, because these sessions can change fares and settlements. */
    OPERATOR_STAFF(Duration.ofMinutes(30), Duration.ofHours(12)),
    PLATFORM_ADMIN(Duration.ofMinutes(30), Duration.ofHours(12));

    private final Duration longestUnused;
    private final Duration longestSession;

    Role(Duration longestUnused, Duration longestSession) {
        this.longestUnused = longestUnused;
        this.longestSession = longestSession;
    }

    /** A session ends after this time without a request. */
    Duration longestUnused() {
        return longestUnused;
    }

    /** A session ends this long after signing in, however much it is used. */
    Duration longestSession() {
        return longestSession;
    }
}
