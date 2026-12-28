package com.farebridge.booking;

import java.time.Duration;
import java.time.Instant;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Finishes payments that were interrupted, such as by a crash between the charge and the confirmation, and that the rider
 * didn't try again (BKG-02). So nobody stays charged without a booking.
 */
@Component
@EnableScheduling
class UnfinishedPayments {

    /** Long enough for a request that is still being answered. Finishing one too early is safe, but would decline it. */
    private static final Duration TIME_TO_ANSWER = Duration.ofMinutes(2);

    private static final Logger log = LoggerFactory.getLogger(UnfinishedPayments.class);

    private final BookingRepository bookings;
    private final CheckoutService checkouts;

    UnfinishedPayments(BookingRepository bookings, CheckoutService checkouts) {
        this.bookings = bookings;
        this.checkouts = checkouts;
    }

    @Scheduled(cron = "${farebridge.finish-payments-cron}")
    void finishAll() {
        finishAll(Instant.now());
    }

    void finishAll(Instant now) {
        for (Booking pending : bookings.findPending(now.minus(TIME_TO_ANSWER))) {
            try {
                boolean charged = checkouts.finish(pending, now).isPresent();
                log.warn("Finished the interrupted payment for booking {}: {}", pending.id(), charged ? "confirmed" : "never charged, deleted");
            } catch (RuntimeException e) {
                // The others must not wait for this one. It is tried again next time.
                log.error("Could not finish the interrupted payment for booking {}", pending.id(), e);
            }
        }
    }
}
