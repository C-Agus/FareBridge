package com.farebridge.planning;

import java.time.LocalDate;

/**
 * Names one ride exactly: which run of which trip, and where the rider gets on and off. The search gives it to the
 * client, so that a booking can say which ride it is for.
 *
 * @param startDate the day the trip starts, in the time zone of its first stop. The rider can board on another day.
 * @param boardPosition the place on the route, because a loop can pass the same stop more than once
 */
public record RideId(long tripId, LocalDate startDate, int boardPosition, int alightPosition) {}
