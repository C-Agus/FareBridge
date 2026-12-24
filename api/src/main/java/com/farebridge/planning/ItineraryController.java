package com.farebridge.planning;

import com.farebridge.web.BadRequestException;
import java.time.DateTimeException;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.regex.Pattern;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** The trip search endpoint (PLN-03). */
@RestController
class ItineraryController {

    private static final Pattern DATE = Pattern.compile("\\d{4}-\\d{2}-\\d{2}");
    private static final Pattern TIME = Pattern.compile("\\d{2}:\\d{2}");

    private final TripSearch tripSearch;

    ItineraryController(TripSearch tripSearch) {
        this.tripSearch = tripSearch;
    }

    /** An empty list if no trip matches, which is not an error (PLN-06). */
    record SearchResult(List<Itinerary> itineraries) {}

    @GetMapping("/api/itineraries")
    SearchResult search(
            @RequestParam long from, @RequestParam long to, @RequestParam String date, @RequestParam String time) {
        return new SearchResult(tripSearch.search(from, to, parseDate(date).atTime(parseTime(time))));
    }

    // The patterns also refuse what Java accepts but a rider can't mean here, such as year +999999999, and a
    // time with seconds, which would miss a trip that leaves in that same minute.

    private static LocalDate parseDate(String date) {
        try {
            if (DATE.matcher(date).matches()) {
                return LocalDate.parse(date);
            }
        } catch (DateTimeException e) {
            // Such as 30 February. Explained below.
        }
        throw new BadRequestException("The parameter 'date' must be a real date such as 2027-01-04");
    }

    private static LocalTime parseTime(String time) {
        try {
            if (TIME.matcher(time).matches()) {
                return LocalTime.parse(time);
            }
        } catch (DateTimeException e) {
            // Such as 25:00. Explained below.
        }
        throw new BadRequestException("The parameter 'time' must be a time of day from 00:00 to 23:59");
    }
}
