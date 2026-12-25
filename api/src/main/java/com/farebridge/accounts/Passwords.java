package com.farebridge.accounts;

import java.text.Normalizer;
import java.util.List;
import org.springframework.security.crypto.argon2.Argon2PasswordEncoder;
import org.springframework.stereotype.Component;

/** Hashes and checks passwords (NFR-01). The only class that decides how. */
@Component
class Passwords {

    private static final int SHORTEST = 12;
    private static final int LONGEST = 128;

    /**
     * Argon2id with OWASP's minimum settings: 19 MiB of memory, 2 passes, 1 thread, with a random salt of 16 bytes
     * and a hash of 32. Each hash contains its settings, so changing them here doesn't break older ones.
     */
    private final Argon2PasswordEncoder encoder = new Argon2PasswordEncoder(16, 32, 1, 19 * 1024, 2);

    /** Of no account. See {@link #matchesNothing}. */
    private final String unusedHash = encoder.encode("no account has this password");

    void check(String password, List<String> problems) {
        int length = password == null ? 0 : length(password);
        if (length < SHORTEST) {
            problems.add("The password must have at least " + SHORTEST + " characters");
        } else if (length > LONGEST) {
            problems.add("The password can't be longer than " + LONGEST + " characters");
        } else if (hasBrokenCharacter(password)) {
            problems.add("The password contains a character that isn't valid");
        }
    }

    String hash(String password) {
        return encoder.encode(normalize(password));
    }

    boolean matches(String password, String hash) {
        if (length(password) > LONGEST || hasBrokenCharacter(password)) {
            // No account can have it. Normalizing a very long text can take minutes, which would stall the API. The
            // reply still takes as long as for any other wrong password.
            encoder.matches("", hash);
            return false;
        }
        return encoder.matches(normalize(password), hash);
    }

    /** Takes as long as a real check, so that the time of a reply doesn't tell whether an account exists. */
    void matchesNothing(String password) {
        matches(password, unusedHash);
    }

    /** An emoji is one character, as a person would count it. */
    private static int length(String password) {
        return password.codePointCount(0, password.length());
    }

    /** Half of a surrogate pair, which can't be turned into bytes to hash. */
    private static boolean hasBrokenCharacter(String password) {
        return password.codePoints().anyMatch(c -> Character.getType(c) == Character.SURROGATE);
    }

    /** Devices can send the same letter, such as é, as one character or as two. */
    private static String normalize(String password) {
        return Normalizer.normalize(password, Normalizer.Form.NFC);
    }
}
