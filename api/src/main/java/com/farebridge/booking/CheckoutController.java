package com.farebridge.booking;

import com.farebridge.accounts.User;
import com.farebridge.payment.PaymentMethod;
import com.farebridge.planning.RideId;
import com.farebridge.web.BadRequestException;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Checkout and payment, for riders only (BKG-01, BKG-02, BKG-04). */
@RestController
class CheckoutController {

    private final CheckoutService checkouts;

    CheckoutController(CheckoutService checkouts) {
        this.checkouts = checkouts;
    }

    /** @param rides one parameter for each ride, in travel order */
    @GetMapping("/api/checkout")
    Checkout open(@RequestParam("ride") List<RideId> rides) {
        return checkouts.open(rides, Instant.now());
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
}
