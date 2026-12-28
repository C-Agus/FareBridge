package com.farebridge.booking;

import com.farebridge.money.Money;
import java.time.Instant;
import java.util.List;

/**
 * A saved booking (BKG-03).
 *
 * @param commissionBasisPoints the commission rate that was in force when it was booked (SET-01)
 * @param legs in travel order
 */
public record Booking(long id, long riderId, Instant bookedAt, int commissionBasisPoints, List<BookedLeg> legs) {

    public Booking {
        legs = List.copyOf(legs);
        if (legs.isEmpty()) {
            throw new IllegalArgumentException("A booking needs at least one leg");
        }
    }

    /** Calculated from the fares that were charged, never stored, so it can't disagree with them. */
    public Money total() {
        return legs.stream().map(BookedLeg::fare).reduce(Money::plus).orElseThrow();
    }
}
