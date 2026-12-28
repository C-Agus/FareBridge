package com.farebridge.booking;

import java.security.SecureRandom;
import java.util.stream.Collectors;

/** Makes booking references, such as "K7QF2MXT": short enough to read aloud, and without characters that look alike. */
final class BookingReference {

    private static final String CHARACTERS = "23456789ABCDEFGHJKMNPQRSTVWXYZ";
    private static final int LENGTH = 8;
    private static final SecureRandom RANDOM = new SecureRandom();

    private BookingReference() {}

    static String random() {
        return RANDOM.ints(LENGTH, 0, CHARACTERS.length())
                .mapToObj(i -> String.valueOf(CHARACTERS.charAt(i)))
                .collect(Collectors.joining());
    }
}
