package com.farebridge.network;

import com.farebridge.money.Money;
import java.time.LocalDate;

/**
 * An operator's flat fare per leg (NET-05).
 *
 * @param effectiveFrom the first day on which the fare applies. It applies until the operator's next fare.
 */
public record OperatorFare(long operatorId, LocalDate effectiveFrom, Money amount) {}
