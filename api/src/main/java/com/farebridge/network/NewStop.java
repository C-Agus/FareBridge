package com.farebridge.network;

/**
 * A stop to be saved, with its coordinates in degrees.
 *
 * @param description optional, such as "Main St, northbound side". Null or blank means none. Required in
 *     practice for a stop whose name is already taken by one without a description.
 * @param timeZone an IANA name of a place, such as America/New_York. Nothing checks that it fits the coordinates.
 */
public record NewStop(String name, String description, double latitude, double longitude, String timeZone) {}
