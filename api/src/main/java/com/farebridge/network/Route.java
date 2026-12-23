package com.farebridge.network;

import java.util.List;

/**
 * A saved route (NET-03), with its stops in travel order. The first stop is at position 1. A loop has the
 * same stop at more than one position.
 */
public record Route(long id, long operatorId, TransportMode mode, List<Stop> stops) {}
