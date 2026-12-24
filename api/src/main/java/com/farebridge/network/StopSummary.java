package com.farebridge.network;

/** What a rider needs to recognise a stop. The description is null if the stop has none (NET-02). */
public record StopSummary(long id, String name, String description) {}
