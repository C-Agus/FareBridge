package com.farebridge.booking;

import com.farebridge.accounts.User;
import com.farebridge.payment.PaymentMethod;
import com.farebridge.planning.RideId;
import com.farebridge.web.BadRequestException;
import com.farebridge.web.RequestRefusedException;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Checkout, payment and tickets, for riders only (BKG-01, BKG-02, BKG-04, BKG-05). */
@RestController
class CheckoutController {

    private final CheckoutService checkouts;
    private final BookingRepository bookings;

    CheckoutController(CheckoutService checkouts, BookingRepository bookings) {
        this.checkouts = checkouts;
        this.bookings = bookings;
    }

    /** @param rides one parameter for each ride, in travel order */
    @GetMapping("/api/checkout")
    Checkout open(@RequestParam("ride") List<RideId> rides) {
        return checkouts.open(rides, Instant.now());
    }

    /** @param reference null until the booking is confirmed */
    record Outcome(OutcomeStatus status, String reference) {}

    enum OutcomeStatus {
        /** Nothing was sold with this checkout. */
        NONE,
        /** The payment was interrupted, and will be finished within minutes (D30). */
        PENDING,
        CONFIRMED
    }

    /** For a rider who never got the answer to a payment: what became of it (BKG-04). Changes nothing. */
    @GetMapping("/api/checkout/{checkoutId}")
    Outcome outcome(@PathVariable UUID checkoutId, @AuthenticationPrincipal User rider) {
        return bookings.findByCheckout(rider.id(), checkoutId)
                .map(booking -> booking.status() == BookingStatus.CONFIRMED
                        ? new Outcome(OutcomeStatus.CONFIRMED, booking.reference())
                        : new Outcome(OutcomeStatus.PENDING, null))
                .orElseGet(() -> new Outcome(OutcomeStatus.NONE, null));
    }

    /**
     * @param checkoutId a random UUID that the client makes when checkout opens
     * @param fingerprint from the checkout that the rider saw
     */
    record Payment(UUID checkoutId, List<RideId> rides, String fingerprint, PaymentMethod paymentMethod) {}

    record Confirmation(String reference) {}

    /** A repeat gets the same answer as the first one. */
    @PostMapping("/api/bookings")
    @ResponseStatus(HttpStatus.CREATED)
    Confirmation pay(@RequestBody Payment payment, @AuthenticationPrincipal User rider) {
        if (payment.checkoutId() == null
                || payment.rides() == null
                || payment.rides().stream().anyMatch(Objects::isNull)
                || payment.fingerprint() == null
                || payment.paymentMethod() == null) {
            throw new BadRequestException("A payment needs a checkoutId, rides, a fingerprint and a paymentMethod");
        }
        Booking booking = checkouts.pay(
                rider.id(),
                payment.checkoutId(),
                payment.rides(),
                payment.fingerprint(),
                payment.paymentMethod(),
                Instant.now());
        return new Confirmation(booking.reference());
    }

    /** Says the same about another rider's ticket as about one that doesn't exist. */
    @GetMapping("/api/bookings/{reference}")
    Ticket ticket(@PathVariable String reference, @AuthenticationPrincipal User rider) {
        return bookings.findTicket(rider.id(), reference)
                .orElseThrow(() -> new RequestRefusedException(
                        HttpStatus.NOT_FOUND, "TICKET_NOT_FOUND", "You have no ticket with this booking reference"));
    }
}
