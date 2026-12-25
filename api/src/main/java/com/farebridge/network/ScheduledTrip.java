package com.farebridge.network;

import java.time.DayOfWeek;
import java.util.List;
import java.util.Set;

/**
 * A saved scheduled trip (NET-04): one run of a vehicle along a route.
 *
 * @param runningDays the days on which the trip starts, in the time zone of its route's first stop, even if it
 *     ends after midnight
 * @param stopMinutes one time per position on the route, in travel order, so the first is the time at
 *     position 1. It is in whole minutes after midnight in the time zone of that stop, also called the start.
 *     Each later one is the start plus the real minutes since then, also if the trip crosses into another time
 *     zone or the clocks change: a trip that starts at 23:50 (1430) and takes 20 minutes ends at 1450. The last
 *     is the arrival time. {@link TripStart} turns them into local times.
 */
public record ScheduledTrip(long id, long routeId, Set<DayOfWeek> runningDays, List<Integer> stopMinutes) {}
