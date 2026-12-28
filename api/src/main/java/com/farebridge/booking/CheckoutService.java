package com.farebridge.booking;

import com.farebridge.commission.CommissionRateRepository;
import com.farebridge.payment.ChargeResult;
import com.farebridge.payment.PaymentMethod;
import com.farebridge.payment.PaymentProvider;
import com.farebridge.planning.Itineraries;
import com.farebridge.planning.Itinerary;
import com.farebridge.planning.RideId;
import com.farebridge.web.BadRequestException;
import com.farebridge.web.RequestRefusedException;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

/** Shows what a trip costs (BKG-01), and sells it once (BKG-02, BKG-04). */
@Service
class CheckoutService {

    private static final Logger log = LoggerFactory.getLogger(CheckoutService.class);

    /** Two transfers, the most that PLN-04 allows. */
    private static final int MOST_RIDES = 3;

    private final Itineraries itineraries;
    private final CommissionRateRepository commissionRates;
    private final BookingRepository bookings;
    private final PaymentProvider paymentProvider;

    CheckoutService(
            Itineraries itineraries,
            CommissionRateRepository commissionRates,
            BookingRepository bookings,
            PaymentProvider paymentProvider) {
        this.itineraries = itineraries;
        this.commissionRates = commissionRates;
        this.bookings = bookings;
        this.paymentProvider = paymentProvider;
    }

    /**
     * @param rides in travel order
     * @param now decides whether the trip has left, and which commission rate applies
     */
    Checkout open(List<RideId> rides, Instant now) {
        if (rides.isEmpty() || rides.size() > MOST_RIDES) {
            throw new BadRequestException("A trip has 1 to " + MOST_RIDES + " rides");
        }
        Itinerary itinerary = itineraries.find(rides)
                .orElseThrow(() -> new RequestRefusedException(
                        HttpStatus.CONFLICT, "TRIP_UNAVAILABLE", "This trip can't be booked any more. Search again"));
        if (!itinerary.departure().toInstant().isAfter(now)) {
            throw new RequestRefusedException(
                    HttpStatus.CONFLICT,
                    "TRIP_DEPARTED",
                    "This trip has already left, so it can't be booked. Search for a later one");
        }
        return Checkout.of(itinerary, commissionRates.findInForce(now));
    }

    /**
     * Charges the rider and confirms the booking, once for each checkout. In three steps, so that a charge never gets
     * lost (D30): save the booking as pending, charge, then confirm it together with its payment. If anything goes wrong
     * in between, a repeat or {@link UnfinishedPayments} finishes it.
     *
     * @param checkoutId the same in each attempt to pay for one checkout
     * @param fingerprint the one of the checkout that the rider saw
     */
    Booking pay(
            long riderId, UUID checkoutId, List<RideId> rides, String fingerprint, PaymentMethod method, Instant now) {
        Optional<Booking> earlier = bookings.findByCheckout(riderId, checkoutId);
        // A repeat gets its booking even if the trip has left or changed since.
        if (earlier.isPresent() && earlier.get().status() == BookingStatus.CONFIRMED) {
            return requireSame(earlier.get(), fingerprint);
        }
        Checkout checkout;
        try {
            checkout = openUnchanged(rides, fingerprint, now);
        } catch (RequestRefusedException refusal) {
            // An earlier attempt may have charged the rider while the trip could still be sold.
            Optional<Booking> finished = earlier.flatMap(booking -> finishForRider(booking, now));
            if (finished.isPresent()) {
                return requireSame(finished.get(), fingerprint);
            }
            throw refusal;
        }
        if (earlier.isPresent() && !earlier.get().checkoutFingerprint().equals(fingerprint)) {
            finishForRider(earlier.get(), now); // Makes room for this one, unless it was charged.
        }
        Booking booking = requireSame(bookings.savePending(riderId, checkoutId, checkout, now), fingerprint);
        return booking.status() == BookingStatus.CONFIRMED ? booking : chargeAndConfirm(booking, method, now);
    }

    /**
     * Ends a payment that was interrupted: confirms the booking if the rider was charged, and otherwise deletes it.
     *
     * @return the confirmed booking, or empty if it was deleted
     */
    Optional<Booking> finish(Booking pending, Instant now) {
        if (paymentProvider.close(pending.chargeKey())) {
            return Optional.of(bookings.confirm(pending, now));
        }
        bookings.discard(pending);
        // Still there if another request confirmed it meanwhile, such as a free trip, which is never charged.
        return bookings.findById(pending.id());
    }

    private Checkout openUnchanged(List<RideId> rides, String fingerprint, Instant now) {
        Checkout checkout = open(rides, now);
        if (!checkout.fingerprint().equals(fingerprint)) {
            throw new RequestRefusedException(
                    HttpStatus.CONFLICT,
                    "CHECKOUT_CHANGED",
                    "This trip has changed since you opened it, so it wasn't booked. Check it again before you pay");
        }
        return checkout;
    }

    private Booking chargeAndConfirm(Booking pending, PaymentMethod method, Instant now) {
        try {
            ChargeResult result = pending.total().cents() == 0
                    ? ChargeResult.APPROVED // Nothing to charge.
                    : paymentProvider.charge(pending.chargeKey(), pending.total(), method);
            if (result == ChargeResult.APPROVED) {
                return bookings.confirm(pending, now);
            }
            // Not charged. But another request for the same checkout may have paid with another card at the same moment.
            Optional<Booking> paid = finish(pending, now);
            if (paid.isPresent()) {
                return paid.get();
            }
            if (result == ChargeResult.CLOSED) {
                throw new IllegalStateException("The charge was closed, so the next attempt needs a new one");
            }
        } catch (RuntimeException e) {
            throw interrupted(pending, e);
        }
        throw new RequestRefusedException(
                HttpStatus.PAYMENT_REQUIRED,
                "PAYMENT_DECLINED",
                "Your payment was declined, so nothing was booked. Try again, or pay in another way");
    }

    private Optional<Booking> finishForRider(Booking pending, Instant now) {
        try {
            return finish(pending, now);
        } catch (RuntimeException e) {
            throw interrupted(pending, e);
        }
    }

    /** Nobody knows yet whether the rider was charged, so the message must not say that they weren't. */
    private static RequestRefusedException interrupted(Booking pending, RuntimeException cause) {
        log.error("The payment for booking {} was interrupted, and will be finished later", pending.id(), cause);
        return new RequestRefusedException(
                HttpStatus.SERVICE_UNAVAILABLE,
                "PAYMENT_INTERRUPTED",
                "We couldn't confirm your payment. Try again here: you won't be charged twice");
    }

    private static Booking requireSame(Booking booking, String fingerprint) {
        if (!booking.checkoutFingerprint().equals(fingerprint)) {
            throw new RequestRefusedException(
                    HttpStatus.CONFLICT,
                    "CHECKOUT_ALREADY_USED",
                    "This checkout was already used to pay for a trip. To book another one, search again");
        }
        return booking;
    }
}
