package com.farebridge.commission;

import java.time.LocalDate;

/**
 * The platform's share of each leg's fare (SET-01).
 *
 * @param effectiveFrom the first day on which the rate applies, in the platform's time zone. It applies until the next
 *     rate.
 * @param basisPoints hundredths of a percent, so 1000 is 10%
 */
public record CommissionRate(LocalDate effectiveFrom, int basisPoints) {}
