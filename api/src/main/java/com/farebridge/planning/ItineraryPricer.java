package com.farebridge.planning;

import com.farebridge.network.OperatorFare;
import com.farebridge.network.OperatorFareRepository;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.springframework.stereotype.Component;

/** Prices the rides of an itinerary (PLN-05): each at its operator's flat fare, with no transfer discount. */
@Component
class ItineraryPricer {

    private final OperatorFareRepository fares;

    ItineraryPricer(OperatorFareRepository fares) {
        this.fares = fares;
    }

    /**
     * Uses the fare in force on the date the rider boards each ride, in the local time of that stop, also if the
     * trip started the day before. Empty if any operator has no fare on that date: without a price the itinerary
     * can't be sold, and it must never look free (D19).
     */
    Optional<Itinerary> price(List<Ride> rides) {
        List<Leg> legs = new ArrayList<>();
        for (Ride ride : rides) {
            Optional<OperatorFare> fare =
                    fares.findInForce(ride.operator().id(), ride.departure().toLocalDate());
            if (fare.isEmpty()) {
                return Optional.empty();
            }
            legs.add(Leg.of(ride, fare.get().amount()));
        }
        return Optional.of(new Itinerary(legs));
    }
}
