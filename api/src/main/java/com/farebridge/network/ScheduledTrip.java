package com.farebridge.network;

import java.time.DayOfWeek;
import java.util.List;
import java.util.Set;

/**
 * A saved scheduled trip (NET-04): one run of a vehicle along a route.
 *
 * @param runningDays the days on which the trip starts, even if it ends after midnight
 * @param stopMinutes one time per position on the route, in travel order, so the first is the time at
 *     position 1. Each is in whole minutes after midnight of the day the trip starts, in the town's local
 *     time: 00:10 the next day is 1450. The last is the arrival time.
 */
public record ScheduledTrip(long id, long routeId, Set<DayOfWeek> runningDays, List<Integer> stopMinutes) {}
