package com.farebridge.network;

import java.util.List;

/** A route to be saved, with the ids of its stops in travel order. */
public record NewRoute(long operatorId, TransportMode mode, List<Long> stopIds) {}
