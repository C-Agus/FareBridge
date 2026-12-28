package com.farebridge.booking;

import java.time.OffsetDateTime;
import java.time.ZoneId;

/**
 * A departure or an arrival, as it was when it was booked.
 *
 * @param time the date and time on the clock at the stop. With its offset it is also the exact moment.
 * @param timeZone the one of the stop
 */
public record BookedTime(OffsetDateTime time, ZoneId timeZone) {}
