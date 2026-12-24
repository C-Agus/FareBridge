package com.farebridge.planning;

import com.farebridge.money.Money;
import com.farebridge.network.StopSummary;
import com.farebridge.network.TransportMode;
import java.time.LocalDateTime;

/** One ride of an itinerary, with its fare. The components are the fields of the JSON response. */
record Leg(
        OperatorSummary operator,
        TransportMode mode,
        StopSummary from,
        StopSummary to,
        LocalDateTime departure,
        LocalDateTime arrival,
        Money fare) {

    static Leg of(Ride ride, Money fare) {
        return new Leg(
                ride.operator(), ride.mode(), ride.from(), ride.to(), ride.departure(), ride.arrival(), fare);
    }
}
