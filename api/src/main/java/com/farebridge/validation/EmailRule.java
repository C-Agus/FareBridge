package com.farebridge.validation;

import java.util.regex.Pattern;

/** The rule that all email addresses share. */
public final class EmailRule {

    /** Only the basic shape: something, an @, something. NUL is excluded because PostgreSQL can't store it. */
    private static final Pattern EMAIL = Pattern.compile("[^@\\s\\x00]+@[^@\\s\\x00]+");

    private EmailRule() {}

    public static boolean looksLikeAnEmail(String text) {
        return EMAIL.matcher(text).matches();
    }
}
