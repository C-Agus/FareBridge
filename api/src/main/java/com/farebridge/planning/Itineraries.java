package com.farebridge.planning;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.springframework.stereotype.Service;

/** Finds an itinerary again that a search has listed, with today's schedule and fares (BKG-03). */
@Service
public class Itineraries {

    private final RideRepository rides;
    private final ItineraryPricer pricer;

    Itineraries(RideRepository rides, ItineraryPricer pricer) {
        this.rides = rides;
        this.pricer = pricer;
    }

    /**
     * Empty if it can't be sold (any more): a trip doesn't run that day, its operator is suspended or has no fare, or
     * the rides don't follow each other. It doesn't look at whether the trip has left (BKG-01).
     *
     * @param ids in travel order
     */
    public Optional<Itinerary> find(List<RideId> ids) {
        List<Ride> found = new ArrayList<>();
        for (RideId id : ids) {
            Optional<Ride> ride = rides.findById(id);
            if (ride.isEmpty() || (!found.isEmpty() && !ride.get().canFollow(found.getLast()))) {
                return Optional.empty();
            }
            found.add(ride.get());
        }
        return found.isEmpty() ? Optional.empty() : pricer.price(found);
    }
}
