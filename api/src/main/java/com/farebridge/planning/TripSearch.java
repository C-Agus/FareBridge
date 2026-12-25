package com.farebridge.planning;

import com.farebridge.network.Stop;
import com.farebridge.network.StopRepository;
import com.farebridge.web.BadRequestException;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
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
     * Itineraries that depart within three hours of the time, both ends included.
     *
     * @param time local to the origin. The caller always says when: the server's clock runs in another zone. A
     *     time that the clocks skip counts as an hour later.
     * @param offset tells apart the two times that are the same when the clocks go back. If it is null, or isn't
     *     one of those two, the first counts.
     */
    SearchResult search(long fromStopId, long toStopId, LocalDateTime time, ZoneOffset offset) {
        if (fromStopId == toStopId) {
            throw new BadRequestException("SAME_STOP", "The origin and the destination are the same stop");
        }
        Stop from = findStop(fromStopId);
        Stop to = findStop(toStopId);
        SearchWindow window = windowFrom(ZonedDateTime.ofLocal(time, from.timeZone(), offset));
        List<Itinerary> itineraries = rides.findDirect(from, to, window).stream()
                .map(ride -> pricer.price(List.of(ride)))
                .flatMap(Optional::stream)
                .sorted(BEST_FIRST)
                .toList();
        return new SearchResult(window, itineraries);
    }

    /** Three real hours, also on a night when the clocks change. */
    private static SearchWindow windowFrom(ZonedDateTime start) {
        return new SearchWindow(start.toOffsetDateTime(), start.plus(WINDOW).toOffsetDateTime());
    }

    private Stop findStop(long id) {
        return stops.findById(id)
                .orElseThrow(() -> new BadRequestException("UNKNOWN_STOP", "Stop " + id + " doesn't exist"));
    }
}
