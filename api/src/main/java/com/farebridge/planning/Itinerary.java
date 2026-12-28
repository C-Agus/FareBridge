package com.farebridge.planning;

import com.farebridge.money.Money;
import com.fasterxml.jackson.annotation.JsonProperty;
import java.time.OffsetDateTime;
import java.util.List;

/** One way to get from origin to destination: its legs in travel order. For now there is always one (PLN-04). */
public record Itinerary(List<Leg> legs) {

    public Itinerary {
        legs = List.copyOf(legs);
        if (legs.isEmpty()) {
            throw new IllegalArgumentException("An itinerary needs at least one leg");
        }
    }

    /** The sum of the legs' fares (PLN-05). Calculated, never stored, so it can't disagree with them. */
    @JsonProperty("total")
    public Money total() {
        return legs.stream().map(Leg::fare).reduce(Money::plus).orElseThrow();
    }

    public OffsetDateTime departure() {
        return legs.getFirst().departure();
    }

    OffsetDateTime arrival() {
        return legs.getLast().arrival();
    }
}
