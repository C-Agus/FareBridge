package com.farebridge.booking;

import com.farebridge.commission.CommissionRateRepository;
import com.farebridge.money.Money;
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
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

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
     * Confirms the booking and charges the rider. Everything is saved together, or nothing is.
     *
     * <p>The charge comes last, so that nothing which can go wrong before it costs the rider money. Only the commit
     * itself can still fail afterwards. See {@link UnsavedCharge} and D30.
     *
     * @param checkoutId the same in each attempt to pay for one checkout
     * @param fingerprint the one of the checkout that the rider saw
     */
    @Transactional
    Booking pay(
            long riderId, UUID checkoutId, List<RideId> rides, String fingerprint, PaymentMethod method, Instant now) {
        bookings.waitForOthers(riderId, checkoutId);
        // Before anything else, because a repeat gets its booking even if the trip has left or changed since.
        Optional<Booking> existing = bookings.findByCheckout(riderId, checkoutId);
        if (existing.isPresent()) {
            if (!existing.get().checkoutFingerprint().equals(fingerprint)) {
                throw new RequestRefusedException(
                        HttpStatus.CONFLICT,
                        "CHECKOUT_ALREADY_USED",
                        "You have already paid for this checkout, and that trip is booked. To book another one, search again");
            }
            return existing.get();
        }

        Checkout checkout = open(rides, now);
        if (!checkout.fingerprint().equals(fingerprint)) {
            throw new RequestRefusedException(
                    HttpStatus.CONFLICT,
                    "CHECKOUT_CHANGED",
                    "This trip has changed since you opened it, so it wasn't booked. Check it again before you pay");
        }
        Booking booking = bookings.save(riderId, checkoutId, checkout, now);
        if (booking.total().cents() > 0) { // Otherwise there is nothing to charge.
            String chargeKey = riderId + "-" + checkoutId;
            bookings.savePayment(booking, chargeKey, now);
            charge(chargeKey, booking.total(), method);
        }
        return booking;
    }

    /** Undoes the whole transaction if the charge is declined. */
    private void charge(String key, Money amount, PaymentMethod method) {
        UnsavedCharge unsaved = new UnsavedCharge(key, amount);
        TransactionSynchronizationManager.registerSynchronization(unsaved);
        if (!paymentProvider.charge(key, amount, method)) {
            unsaved.declined = true;
            throw new RequestRefusedException(
                    HttpStatus.PAYMENT_REQUIRED,
                    "PAYMENT_DECLINED",
                    "Your payment was declined, so nothing was booked. Try again, or pay in another way");
        }
    }

    /**
     * Logs a charge that may have been made without its booking, so that a person can refund it: the commit failed, or
     * the provider didn't say whether it charged. The log is then the only place that knows.
     */
    private static final class UnsavedCharge implements TransactionSynchronization {

        private final String key;
        private final Money amount;
        private boolean declined;

        UnsavedCharge(String key, Money amount) {
            this.key = key;
            this.amount = amount;
        }

        @Override
        public void afterCompletion(int status) {
            if (status != STATUS_COMMITTED && !declined) {
                log.error("A rider may have been charged without a booking. Charge key: {}, amount: {}", key, amount);
            }
        }
    }
}
