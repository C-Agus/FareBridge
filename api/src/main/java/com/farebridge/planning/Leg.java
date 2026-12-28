package com.farebridge.planning;

import com.farebridge.money.Money;
import com.farebridge.network.StopSummary;
import com.farebridge.network.TransportMode;
import java.time.OffsetDateTime;

/**
 * One ride of an itinerary, with its fare. The components are the fields of the JSON response. Each time is local
 * to its own stop, with its offset from UTC, such as "2027-01-04T09:05:00-05:00" (D22).
 *
 * @param ride names the ride, to book it (BKG-03)
 */
public record Leg(
        RideId ride,
        OperatorSummary operator,
        TransportMode mode,
        StopSummary from,
        StopSummary to,
        OffsetDateTime departure,
        OffsetDateTime arrival,
        Money fare) {

    static Leg of(Ride ride, Money fare) {
        return new Leg(
                ride.id(),
                ride.operator(),
                ride.mode(),
                ride.from(),
                ride.to(),
                ride.departure(),
                ride.arrival(),
                fare);
    }
}
