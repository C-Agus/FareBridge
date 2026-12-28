package com.farebridge.booking;

import com.farebridge.money.Money;
import com.farebridge.network.StopSummary;
import com.farebridge.network.TransportMode;
import com.farebridge.planning.OperatorSummary;
import com.fasterxml.jackson.annotation.JsonProperty;
import java.time.OffsetDateTime;
import java.util.List;

/**
 * What a rider shows when boarding (BKG-05). The components are the fields of the JSON response. Names are the ones of
 * today, which are on the signs, and all the rest is as it was sold (D28).
 *
 * @param legs in travel order
 */
record Ticket(String reference, List<TicketLeg> legs) {

    /** Has the same fields as a leg in the search, so that the client can show both in the same way. */
    record TicketLeg(
            OperatorSummary operator,
            TransportMode mode,
            StopSummary from,
            StopSummary to,
            OffsetDateTime departure,
            OffsetDateTime arrival,
            Money fare) {}

    Ticket {
        legs = List.copyOf(legs);
    }

    /** What the rider paid. */
    @JsonProperty("total")
    Money total() {
        return legs.stream().map(TicketLeg::fare).reduce(Money::plus).orElseThrow();
    }
}
