package com.farebridge.planning;

import java.time.ZoneId;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Tells the client which time zone decides "now", "today" and "past" (PLN-01, D17). The API itself still never
 * decides what "now" is (D19).
 */
@RestController
class TownController {

    private final Town town;

    /** An unusable time zone stops the API from starting, because searches would use the wrong time. */
    TownController(@Value("${farebridge.town-time-zone}") String timeZone) {
        // Java also accepts offsets such as "UTC+5", which browsers don't, and which ignore daylight saving time.
        if (!ZoneId.getAvailableZoneIds().contains(timeZone)) {
            throw new IllegalArgumentException("The setting farebridge.town-time-zone must be a time zone name such as "
                    + "America/New_York, but is '" + timeZone + "'");
        }
        this.town = new Town(timeZone);
    }

    /** @param timeZone an IANA name, such as America/New_York */
    record Town(String timeZone) {}

    @GetMapping("/api/town")
    Town town() {
        return town;
    }
}
