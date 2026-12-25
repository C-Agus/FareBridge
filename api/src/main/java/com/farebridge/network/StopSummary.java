package com.farebridge.network;

import java.time.ZoneId;

/**
 * What a rider needs to recognise a stop, and to know what time it is there (NET-02).
 *
 * @param description null if the stop has none
 * @param timeZone in JSON its name, such as "America/New_York"
 */
public record StopSummary(long id, String name, String description, ZoneId timeZone) {}
