package com.farebridge.validation;

import java.util.regex.Pattern;

/** The rule that all email addresses share. */
public final class EmailRule {

    /**
     * Only the basic shape: something, an @, something. Without spaces of any alphabet, which PostgreSQL would refuse
     * too, and without what it can't store: NUL and half of a surrogate pair.
     */
    private static final Pattern EMAIL =
            Pattern.compile("[^@\\p{IsWhite_Space}\\x00\\p{Cs}]+@[^@\\p{IsWhite_Space}\\x00\\p{Cs}]+");

    private EmailRule() {}

    public static boolean looksLikeAnEmail(String text) {
        return EMAIL.matcher(text).matches();
    }
}
