package com.farebridge.booking;

import com.farebridge.money.Money;
import java.time.LocalDate;

/**
 * One ride of a booking (BKG-03).
 *
 * @param tripStartDate the day the trip starts, in the time zone of its first stop
 * @param fare what the rider was charged for this leg, whatever the operator charges now
 */
public record BookedLeg(
        long operatorId,
        long tripId,
        LocalDate tripStartDate,
        long fromStopId,
        long toStopId,
        BookedTime departure,
        BookedTime arrival,
        Money fare) {

    /** The day the rider boards, which can differ from the one on which the trip starts. */
    public LocalDate travelDate() {
        return departure.time().toLocalDate();
    }
}
