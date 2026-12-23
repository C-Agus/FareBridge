package com.farebridge.network;

import java.util.Set;

/** An operator to be saved. It has no status, because a new operator always starts as active (NET-01). */
public record NewOperator(String name, Set<TransportMode> modes, String contactEmail) {}
