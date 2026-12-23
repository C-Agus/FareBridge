package com.farebridge.network;

import java.util.Set;

/** A saved transit operator (NET-01). */
public record Operator(
        long id, String name, Set<TransportMode> modes, String contactEmail, OperatorStatus status) {}
