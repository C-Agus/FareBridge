package com.farebridge.validation;

import java.util.List;

/** The input breaks one or more rules, so nothing was saved. Lists every problem found, in plain words. */
public class ValidationException extends RuntimeException {

    private final List<String> problems;

    public ValidationException(List<String> problems) {
        super(String.join("; ", problems));
        this.problems = List.copyOf(problems);
    }

    public List<String> problems() {
        return problems;
    }

    public static void throwIfAny(List<String> problems) {
        if (!problems.isEmpty()) {
            throw new ValidationException(problems);
        }
    }
}
