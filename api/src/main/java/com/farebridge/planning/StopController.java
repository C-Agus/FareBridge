package com.farebridge.planning;

import com.farebridge.network.StopRepository;
import com.farebridge.network.StopSummary;
import com.farebridge.web.BadRequestException;
import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Suggests stops as a rider types a name (PLN-02). */
@RestController
class StopController {

    private static final int SHORTEST_SEARCH = 2;
    private static final int MOST_SUGGESTIONS = 10;

    private final StopRepository stops;

    StopController(StopRepository stops) {
        this.stops = stops;
    }

    /** An empty list if nothing matches. */
    record Suggestions(List<StopSummary> stops) {}

    @GetMapping("/api/stops")
    Suggestions suggest(@RequestParam String name) {
        String text = name.strip();
        if (text.length() < SHORTEST_SEARCH) {
            throw new BadRequestException("Type at least " + SHORTEST_SEARCH + " characters of the stop's name");
        }
        if (text.indexOf('\0') >= 0) {
            // PostgreSQL can't store this character, so it can't search for it either.
            throw new BadRequestException("The parameter 'name' isn't valid");
        }
        return new Suggestions(stops.search(text, MOST_SUGGESTIONS));
    }
}
