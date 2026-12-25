package com.farebridge.network;

import java.time.LocalDate;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;

/**
 * The start of a scheduled trip on one date (NET-04), from which the time at each of its stops follows. This is
 * the only place that turns stored minutes into real times.
 *
 * @param date the day the trip starts, in {@code timeZone}
 * @param minutes the stored time at the first stop, in minutes after midnight
 * @param timeZone the one of the route's first stop
 */
public record TripStart(LocalDate date, int minutes, ZoneId timeZone) {

    /**
     * When the trip is at a stop, in that stop's local time. The offset tells apart the two 1:30s of the night
     * on which the clocks go back.
     *
     * @param stopMinutes the stored time at that stop, in the form described in {@link ScheduledTrip}
     */
    public OffsetDateTime timeAt(int stopMinutes, ZoneId stopTimeZone) {
        // A start in the hour that the clocks skip moves to an hour later, and one in the hour that they repeat
        // is the first of the two. Calendars follow the same rule (RFC 5545, 3.3.5), and it is Java's own.
        ZonedDateTime start = ZonedDateTime.of(date, LocalTime.ofSecondOfDay(minutes * 60L), timeZone);
        // Adds real minutes, not minutes on the clock.
        return start.plusMinutes(stopMinutes - minutes)
                .withZoneSameInstant(stopTimeZone)
                .toOffsetDateTime();
    }
}
