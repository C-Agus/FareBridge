package com.farebridge.validation;

import java.util.List;

/** The rule that the names of operators, stops and people share. */
public final class NameRule {

    private NameRule() {}

    /** Adds a problem if the name can't be stored. {@code owner} starts the message, such as "A stop". */
    public static void check(String owner, String name, List<String> problems) {
        if (name == null || name.isBlank()) {
            problems.add(owner + " needs a name");
        } else if (name.indexOf('\0') >= 0) {
            // Java allows this character in text, but PostgreSQL can't store it.
            problems.add(owner + "'s name can't contain a NUL character");
        }
    }
}
