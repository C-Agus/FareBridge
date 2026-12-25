package com.farebridge.network;

import java.time.ZoneId;

/**
 * A saved stop (NET-02). It has no operator: operators serve it through their routes.
 *
 * @param description tells apart stops with the same name. Null if the stop has none.
 * @param timeZone decides the local time at the stop (D21)
 */
public record Stop(long id, String name, String description, double latitude, double longitude, ZoneId timeZone) {

    public StopSummary summary() {
        return new StopSummary(id, name, description, timeZone);
    }
}
