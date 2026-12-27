package com.farebridge.accounts;

import com.farebridge.web.RequestRefusedException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Refuses to check passwords for an email address after 10 failures within 15 minutes, for 15 minutes after the last
 * of them (NFR-10). It never looks at whether the address has an account.
 *
 * <p>All times come from the database's clock, so that they agree if the API runs more than once.
 */
@Component
class SignInLimiter {

    private final JdbcClient jdbc;

    SignInLimiter(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /**
     * Call before checking a password. The attempt counts as failed until {@link #succeeded} says otherwise. If it only
     * counted after the check, many guesses sent at once would all be checked before the first one counted.
     *
     * @return the ID of the attempt
     * @throws RequestRefusedException if there were too many. A refused attempt doesn't count, so it doesn't make the
     *     wait longer.
     */
    @Transactional
    public long start(String email) {
        byte[] hash = hash(UserRepository.normalize(email));
        waitForOthers(hash);
        deleteOld();
        if (isRefused(hash)) {
            throw new RequestRefusedException(
                    HttpStatus.TOO_MANY_REQUESTS,
                    "TOO_MANY_ATTEMPTS",
                    "Too many failed attempts to sign in with this email address. Try again in 15 minutes");
        }
        return jdbc.sql("INSERT INTO sign_in_attempts (email_hash) VALUES (:hash) RETURNING id")
                .param("hash", hash)
                .query(Long.class)
                .single();
    }

    /** The password was right, so this attempt and the failures before it stop counting. */
    @Transactional
    public void succeeded(String email, long attempt) {
        byte[] hash = hash(UserRepository.normalize(email));
        waitForOthers(hash);
        // Not those that started later: their passwords are still being checked.
        jdbc.sql("DELETE FROM sign_in_attempts WHERE email_hash = :hash AND id <= :attempt")
                .param("hash", hash)
                .param("attempt", attempt)
                .update();
    }

    /** Until the end of the transaction, others with the same address wait, so that each sees what was before it. */
    private void waitForOthers(byte[] hash) {
        jdbc.sql("SELECT pg_advisory_xact_lock(hashtextextended(encode(:hash, 'hex'), 0))")
                .param("hash", hash)
                .query((row, n) -> true)
                .single();
    }

    /** True if the last 10 failures were within 15 minutes, and the last of them was less than 15 minutes ago. */
    private boolean isRefused(byte[] hash) {
        return jdbc.sql("""
                        SELECT count(*) = 10
                            AND max(attempted_at) - min(attempted_at) <= interval '15 minutes'
                            AND max(attempted_at) > clock_timestamp() - interval '15 minutes'
                        FROM (
                            SELECT attempted_at FROM sign_in_attempts
                            WHERE email_hash = :hash
                            ORDER BY attempted_at DESC
                            LIMIT 10) AS last_ones""")
                .param("hash", hash)
                .query(Boolean.class)
                .single();
    }

    /**
     * After half an hour an attempt can't matter any more: 15 minutes in which failures add up, and 15 of waiting.
     * Skips rows that another request is deleting, because two that wait for each other would fail.
     */
    private void deleteOld() {
        jdbc.sql("""
                        DELETE FROM sign_in_attempts
                        WHERE id IN (
                            SELECT id FROM sign_in_attempts
                            WHERE attempted_at < clock_timestamp() - interval '30 minutes'
                            FOR UPDATE SKIP LOCKED)""")
                .update();
    }

    private static byte[] hash(String email) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(email.getBytes(StandardCharsets.UTF_8));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e); // Every Java platform must have it.
        }
    }
}
