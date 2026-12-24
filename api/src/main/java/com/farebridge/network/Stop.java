package com.farebridge.network;

/**
 * A saved stop (NET-02). It has no operator: operators serve it through their routes.
 *
 * @param description tells apart stops with the same name. Null if the stop has none.
 */
public record Stop(long id, String name, String description, double latitude, double longitude) {

    public StopSummary summary() {
        return new StopSummary(id, name, description);
    }
}
