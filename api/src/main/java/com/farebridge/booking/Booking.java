package com.farebridge.booking;

import com.farebridge.money.Money;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * A saved booking (BKG-03).
 *
 * @param reference what the rider shows when boarding
 * @param checkoutId the checkout that was paid for (BKG-04)
 * @param checkoutFingerprint what the rider saw there
 * @param chargeKey names the charge at the payment provider
 * @param commissionBasisPoints the commission rate that was in force when it was booked (SET-01)
 * @param legs in travel order
 */
public record Booking(
        long id,
        String reference,
        BookingStatus status,
        long riderId,
        UUID checkoutId,
        String checkoutFingerprint,
        UUID chargeKey,
        Instant bookedAt,
        int commissionBasisPoints,
        List<BookedLeg> legs) {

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
