package com.farebridge.planning;

import com.farebridge.network.StopSummary;
import com.farebridge.network.TransportMode;
import java.time.LocalDateTime;

/**
 * One trip that a rider can take between two stops, not priced yet. Times are local to the town, with their
 * real dates, also for a trip that started the day before.
 */
record Ride(
        OperatorSummary operator,
        TransportMode mode,
        StopSummary from,
        StopSummary to,
        LocalDateTime departure,
        LocalDateTime arrival) {}
