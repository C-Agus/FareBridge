package com.farebridge.planning;

import com.farebridge.network.StopSummary;
import com.farebridge.network.TransportMode;
import java.time.OffsetDateTime;

/**
 * One trip that a rider can take between two stops, not priced yet. The departure is in the local time of
 * {@code from} and the arrival in that of {@code to}, with their real dates, also for a trip that started the day
 * before.
 */
record Ride(
        RideId id,
        OperatorSummary operator,
        TransportMode mode,
        StopSummary from,
        StopSummary to,
        OffsetDateTime departure,
        OffsetDateTime arrival) {

    /** Whether a rider can take this ride after the other one: from the stop where that ends, and not before it does. */
    boolean canFollow(Ride previous) {
        return from.id() == previous.to().id() && !departure.isBefore(previous.arrival());
    }
}
