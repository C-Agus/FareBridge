package com.farebridge.planning;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonValue;
import java.time.LocalDate;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Names one ride exactly: which run of which trip, and where the rider gets on and off. The search gives it to the
 * client, so that a booking can say which ride it is for. In JSON and in addresses it is one text, such as
 * "12_2027-01-04_1_3", which the client passes on as it is.
 *
 * @param startDate the day the trip starts, in the time zone of its first stop. The rider can board on another day.
 * @param boardPosition the place on the route, because a loop can pass the same stop more than once
 */
public record RideId(long tripId, LocalDate startDate, int boardPosition, int alightPosition) {

    /** The limits keep every number within its type, and every date within what PostgreSQL can store. */
    private static final Pattern TEXT = Pattern.compile("(\\d{1,18})_(\\d{4}-\\d{2}-\\d{2})_(\\d{1,9})_(\\d{1,9})");

    /** Spring also finds this method by its name, for the parameters of an address. */
    @JsonCreator
    public static RideId valueOf(String text) {
        Matcher parts = TEXT.matcher(text);
        if (!parts.matches()) {
            throw new IllegalArgumentException("Not a ride: " + text);
        }
        return new RideId(
                Long.parseLong(parts.group(1)),
                LocalDate.parse(parts.group(2)),
                Integer.parseInt(parts.group(3)),
                Integer.parseInt(parts.group(4)));
    }

    @Override
    @JsonValue
    public String toString() {
        return tripId + "_" + startDate + "_" + boardPosition + "_" + alightPosition;
    }
}
