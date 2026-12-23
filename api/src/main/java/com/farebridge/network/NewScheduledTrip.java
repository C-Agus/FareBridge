package com.farebridge.network;

import java.time.DayOfWeek;
import java.util.List;
import java.util.Set;

/**
 * A scheduled trip to be saved.
 *
 * @param runningDays the days on which the trip starts
 * @param stopMinutes one time per position on the route, in travel order, in the form described in
 *     {@link ScheduledTrip}
 */
public record NewScheduledTrip(long routeId, Set<DayOfWeek> runningDays, List<Integer> stopMinutes) {}
