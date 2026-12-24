package com.farebridge.planning;

import com.farebridge.network.Stop;
import com.farebridge.network.StopRepository;
import com.farebridge.web.BadRequestException;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import org.springframework.stereotype.Service;

/** Finds ways to get from one stop to another (PLN-03). Direct trips only, until PLN-04. */
@Service
class TripSearch {

    private static final Duration WINDOW = Duration.ofHours(3);

    /** The earliest arrival first. Of two that arrive together, the one that lets the rider leave later. */
    private static final Comparator<Itinerary> BEST_FIRST = Comparator.comparing(Itinerary::arrival)
            .thenComparing(Itinerary::departure, Comparator.reverseOrder());

    private final StopRepository stops;
    private final RideRepository rides;
    private final ItineraryPricer pricer;

    TripSearch(StopRepository stops, RideRepository rides, ItineraryPricer pricer) {
        this.stops = stops;
        this.rides = rides;
        this.pricer = pricer;
    }

    /**
     * Itineraries that depart within three hours of the time, both ends included. Empty if there are none.
     *
     * @param time local to the town. The caller always says when: the server's clock runs in another zone.
     */
    List<Itinerary> search(long fromStopId, long toStopId, LocalDateTime time) {
        if (fromStopId == toStopId) {
            throw new BadRequestException("SAME_STOP", "The origin and the destination are the same stop");
        }
        Stop from = findStop(fromStopId);
        Stop to = findStop(toStopId);
        return rides.findDirect(from, to, time, time.plus(WINDOW)).stream()
                .map(ride -> pricer.price(List.of(ride)))
                .flatMap(Optional::stream)
                .sorted(BEST_FIRST)
                .toList();
    }

    private Stop findStop(long id) {
        return stops.findById(id)
                .orElseThrow(() -> new BadRequestException("UNKNOWN_STOP", "Stop " + id + " doesn't exist"));
    }
}
