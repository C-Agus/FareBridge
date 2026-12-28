package com.farebridge.commission;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Decides dates that belong to no stop, such as the day on which a commission rate starts (SET-01, D21). Times of trips
 * use the time zone of their stop instead. An unknown time zone stops the API from starting.
 */
@Component
class PlatformTimeZone {

    private final ZoneId zone;

    PlatformTimeZone(@Value("${farebridge.platform-time-zone}") String zone) {
        this.zone = ZoneId.of(zone);
    }

    LocalDate dateAt(Instant moment) {
        return LocalDate.ofInstant(moment, zone);
    }
}
