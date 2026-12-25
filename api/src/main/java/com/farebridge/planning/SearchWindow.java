package com.farebridge.planning;

import java.time.OffsetDateTime;

/**
 * The departure times that a search covers, both ends included, in the local time of the origin. The client shows
 * them as they are, so that only the API has to know when the clocks change.
 */
record SearchWindow(OffsetDateTime from, OffsetDateTime until) {

    boolean includes(OffsetDateTime departure) {
        return !departure.isBefore(from) && !departure.isAfter(until);
    }
}
