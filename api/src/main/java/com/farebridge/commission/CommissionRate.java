package com.farebridge.commission;

import com.farebridge.money.Money;
import java.time.LocalDate;

/**
 * The platform's share of each leg's fare (SET-01).
 *
 * @param effectiveFrom the first day on which the rate applies, in the platform's time zone. It applies until the next
 *     rate.
 * @param basisPoints hundredths of a percent, so 1000 is 10%
 */
public record CommissionRate(LocalDate effectiveFrom, int basisPoints) {

    /** 100% */
    static final int WHOLE_FARE = 10_000;

    /** The platform's fee on one leg, in whole cents. Half a cent is rounded up (SET-04), so 10% of $1.25 is $0.13. */
    public Money feeOn(Money fare) {
        if (fare.cents() < 0) {
            throw new IllegalArgumentException("A fare can't be negative");
        }
        long inBasisPoints = Math.multiplyExact(fare.cents(), (long) basisPoints);
        // Dividing whole numbers rounds down, so adding half first rounds half up.
        return new Money(Math.addExact(inBasisPoints, WHOLE_FARE / 2) / WHOLE_FARE, fare.currency());
    }
}
