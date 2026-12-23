package com.farebridge.network;

/** A saved stop (NET-02). It has no operator: operators serve it through their routes. */
public record Stop(long id, String name, double latitude, double longitude) {}
