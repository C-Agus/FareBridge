package com.farebridge.booking;

import static com.farebridge.network.TransportMode.BUS;
import static com.farebridge.payment.PaymentMethod.TEST_CARD_APPROVED;
import static com.farebridge.payment.PaymentMethod.TEST_CARD_DECLINED;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

import com.farebridge.accounts.NewUser;
import com.farebridge.accounts.Role;
import com.farebridge.accounts.UserRepository;
import com.farebridge.commission.CommissionRate;
import com.farebridge.commission.CommissionRateRepository;
import com.farebridge.money.Money;
import com.farebridge.network.NetworkTest;
import com.farebridge.network.NewOperator;
import com.farebridge.network.NewRoute;
import com.farebridge.network.NewScheduledTrip;
import com.farebridge.network.OperatorFare;
import com.farebridge.payment.PaymentMethod;
import com.farebridge.payment.ChargeResult;
import com.farebridge.payment.PaymentProvider;
import com.farebridge.planning.RideId;
import com.farebridge.web.RequestRefusedException;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.stream.Stream;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

/** BKG-01, BKG-02 and BKG-04, at moments that the test chooses. */
class CheckoutServiceTest extends NetworkTest {

    private static final LocalDate MONDAY = LocalDate.of(2027, 1, 4);
    /** When the bus leaves Home: 9:05 in Eastern Time. */
    private static final Instant DEPARTURE = Instant.parse("2027-01-04T14:05:00Z");

    private static final Instant BEFORE = DEPARTURE.minusSeconds(60);
    private static final Instant AFTER = DEPARTURE.plusSeconds(60);

    @Autowired
    CheckoutService checkouts;

    @Autowired
    BookingRepository bookings;

    @Autowired
    UnfinishedPayments unfinishedPayments;

    @Autowired
    CommissionRateRepository commissionRates;

    @Autowired
    UserRepository users;

    @MockitoSpyBean
    PaymentProvider provider;

    private final UUID checkoutId = UUID.randomUUID();
    private long rider;
    private long home;
    private long transfer;
    private long bus;
    private RideId busRide;

    @BeforeEach
    void saveARiderAndABus() {
        rider = rider("sam@example.com");
        home = stop("Home");
        transfer = stop("Transfer Stop");
        bus = operator("City Bus", 200);
        busRide = new RideId(trip(bus, List.of(home, transfer), 545, 560), MONDAY, 1, 2);
    }

    /** BKG-01, criterion 2: the example in SET-04, and an operator with two legs, where rounding happens twice. */
    @Test
    void theSharesAndThePlatformFeeAddUpToTheTotal() {
        long clinic = stop("Clinic");
        long van = operator("Van", 125);
        RideId there = new RideId(trip(van, List.of(transfer, clinic), 566, 579), MONDAY, 1, 2);
        RideId back = new RideId(trip(van, List.of(clinic, home), 580, 590), MONDAY, 1, 2);

        Checkout checkout = checkouts.open(List.of(busRide, there, back), BEFORE);

        assertThat(checkout.total()).isEqualTo(Money.usd(450));
        assertThat(checkout.operatorShares()).extracting(share -> share.operator().name() + " " + share.amount().cents())
                .containsExactly("City Bus 180", "Van 224"); // 112 for each leg
        assertThat(checkout.platformFee()).isEqualTo(Money.usd(46)); // 20 + 13 + 13
        assertThat(checkout.operatorShares().stream().map(OperatorShare::amount).reduce(checkout.platformFee(), Money::plus))
                .isEqualTo(checkout.total());
    }

    /** BKG-01, criterion 4. At the minute of departure it is too late. */
    @Test
    void aTripThatHasLeftIsRefused() {
        assertThat(checkouts.open(List.of(busRide), DEPARTURE.minusMillis(1))).isNotNull();

        assertRefused("TRIP_DEPARTED", () -> checkouts.open(List.of(busRide), DEPARTURE));
        // The first leg decides, also if a later one hasn't left yet.
        RideId back = new RideId(trip(bus, List.of(transfer, home), 600, 610), MONDAY, 1, 2);
        assertRefused("TRIP_DEPARTED", () -> checkouts.open(List.of(busRide, back), DEPARTURE));
    }

    /** BKG-02, criterion 1. */
    @Test
    void anApprovedChargeIsOnePaymentForTheTotalAndAConfirmedBooking() {
        Booking booking = pay(TEST_CARD_APPROVED, BEFORE);

        assertThat(booking.status()).isEqualTo(BookingStatus.CONFIRMED);
        assertThat(booking.total()).isEqualTo(Money.usd(200));
        assertThat(chargedInCents()).isEqualTo(200);
        assertThat(rowsIn("payments")).isEqualTo(1);
        assertThat(rowsIn("payments WHERE booking_id = " + booking.id() + " AND amount_cents = 200 AND currency = 'USD'"))
                .isEqualTo(1);
    }

    /** BKG-02, criterion 2. The same checkout can be tried again. */
    @Test
    void aDeclinedChargeWritesNothingAndCanBeRetried() {
        assertRefused("PAYMENT_DECLINED", () -> pay(TEST_CARD_DECLINED, BEFORE));
        assertNothingSaved();

        pay(TEST_CARD_APPROVED, BEFORE);

        assertThat(rowsIn("bookings")).isEqualTo(1);
    }

    /** BKG-02, criterion 3. */
    @Test
    void payingAfterTheDepartureChargesNothing() {
        String fingerprint = checkouts.open(List.of(busRide), BEFORE).fingerprint();

        assertRefused(
                "TRIP_DEPARTED",
                () -> checkouts.pay(rider, checkoutId, List.of(busRide), fingerprint, TEST_CARD_APPROVED, AFTER));

        assertNothingCharged();
    }

    /** BKG-02: nobody pays another price than the one they saw, or for another time. */
    @Test
    void aTripThatChangedSinceCheckoutOpenedChargesNothing() {
        String fingerprint = checkouts.open(List.of(busRide), BEFORE).fingerprint();

        for (String change : List.of(
                "UPDATE operator_fares SET amount_cents = 201",
                "UPDATE operator_fares SET amount_cents = 200; UPDATE stop_times SET minutes = 561 WHERE position = 2")) {
            jdbc.sql(change).update();
            assertRefused(
                    "CHECKOUT_CHANGED",
                    () -> checkouts.pay(rider, checkoutId, List.of(busRide), fingerprint, TEST_CARD_APPROVED, BEFORE));
        }

        assertNothingCharged();
    }

    /** BKG-04: also when the trip has left, its fare has changed, or its operator was suspended in the meantime. */
    @Test
    void aRepeatReturnsTheFirstBooking() {
        String fingerprint = checkouts.open(List.of(busRide), BEFORE).fingerprint();
        Booking first = checkouts.pay(rider, checkoutId, List.of(busRide), fingerprint, TEST_CARD_APPROVED, BEFORE);
        jdbc.sql("UPDATE operator_fares SET amount_cents = 999").update();
        jdbc.sql("UPDATE operators SET status = 'SUSPENDED'").update();

        Booking second = checkouts.pay(rider, checkoutId, List.of(busRide), fingerprint, TEST_CARD_APPROVED, AFTER);

        assertThat(second).isEqualTo(first);
        verify(provider, times(1)).charge(any(), any(), any());
        assertThat(rowsIn("bookings")).isEqualTo(1);
        assertThat(rowsIn("payments")).isEqualTo(1);
    }

    /** BKG-04, criterion 1, at the same moment. All use the same key, so the provider charges once. */
    @Test
    void manyAtOnceChargeAndBookOnce() throws Exception {
        String fingerprint = checkouts.open(List.of(busRide), BEFORE).fingerprint();
        int clicks = 8;
        CountDownLatch start = new CountDownLatch(1);
        Callable<String> click = () -> {
            start.await();
            return checkouts
                    .pay(rider, checkoutId, List.of(busRide), fingerprint, TEST_CARD_APPROVED, BEFORE)
                    .reference();
        };
        try (ExecutorService threads = Executors.newFixedThreadPool(clicks)) {
            List<Future<String>> answers =
                    Stream.generate(() -> threads.submit(click)).limit(clicks).toList();
            start.countDown();

            String first = answers.getFirst().get();
            for (Future<String> answer : answers) {
                assertThat(answer.get()).isEqualTo(first);
            }
        }
        assertBookedAndChargedOnce();
    }

    /** BKG-02: the charge must not get lost if saving fails after it. The rider tries again, or never comes back. */
    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void aChargeWhoseBookingFailedToSaveIsFinished(boolean riderTriesAgain) {
        String fingerprint = checkouts.open(List.of(busRide), BEFORE).fingerprint();
        jdbc.sql("ALTER TABLE payments RENAME TO payments_away").update();
        try {
            assertRefused("PAYMENT_INTERRUPTED", () -> pay(TEST_CARD_APPROVED, BEFORE));
        } finally {
            jdbc.sql("ALTER TABLE payments_away RENAME TO payments").update();
        }
        assertThat(rowsIn("bookings WHERE status = 'CONFIRMED'")).isZero();
        assertThat(chargedInCents()).isEqualTo(200);
        // Meanwhile the trip has left and costs something else. The rider paid in time, for what they saw.
        jdbc.sql("UPDATE operator_fares SET amount_cents = 999").update();

        if (riderTriesAgain) {
            checkouts.pay(rider, checkoutId, List.of(busRide), fingerprint, TEST_CARD_APPROVED, AFTER);
        } else {
            unfinishedPayments.finishAll(BEFORE.plusSeconds(121));
        }

        assertBookedAndChargedOnce();
    }

    /** BKG-02, criterion 3: an attempt that never got to the charge is not charged after the departure. */
    @Test
    void anInterruptedAttemptIsNotChargedAfterTheDeparture() {
        String fingerprint = checkouts.open(List.of(busRide), BEFORE).fingerprint();
        doThrow(new IllegalStateException("No answer")).doCallRealMethod().when(provider).charge(any(), any(), any());
        assertRefused("PAYMENT_INTERRUPTED", () -> pay(TEST_CARD_APPROVED, BEFORE));

        assertRefused(
                "TRIP_DEPARTED",
                () -> checkouts.pay(rider, checkoutId, List.of(busRide), fingerprint, TEST_CARD_APPROVED, AFTER));

        assertNothingSaved();
        assertThat(chargedInCents()).isZero();
    }

    /** BKG-02: the answer got lost, but the rider was charged. */
    @Test
    void aChargeWithoutAnAnswerIsFinished() {
        doAnswer(charge -> {
                    charge.callRealMethod();
                    throw new IllegalStateException("No answer");
                })
                .when(provider)
                .charge(any(), any(), any());
        assertRefused("PAYMENT_INTERRUPTED", () -> pay(TEST_CARD_APPROVED, BEFORE));

        unfinishedPayments.finishAll(BEFORE.plusSeconds(121));

        assertBookedAndChargedOnce();
    }

    /** BKG-02: the job leaves alone what a request may still be busy with, and deletes what was never charged. */
    @Test
    void anAttemptThatNeverChargedIsDeletedAfterTwoMinutes() {
        doThrow(new IllegalStateException("No answer")).when(provider).charge(any(), any(), any());
        assertRefused("PAYMENT_INTERRUPTED", () -> pay(TEST_CARD_APPROVED, BEFORE));

        unfinishedPayments.finishAll(BEFORE.plusSeconds(119));
        assertThat(rowsIn("bookings WHERE status = 'PENDING'")).isEqualTo(1);

        unfinishedPayments.finishAll(BEFORE.plusSeconds(121));
        assertNothingSaved();
    }

    /** BKG-02: while the provider can't say whether the rider was charged, neither can we, also after the departure. */
    @Test
    void aRepeatDuringAnOutageDoesNotSayThatNothingWasCharged() {
        String fingerprint = checkouts.open(List.of(busRide), BEFORE).fingerprint();
        doThrow(new IllegalStateException("No answer")).when(provider).charge(any(), any(), any());
        doThrow(new IllegalStateException("No answer")).when(provider).close(any());
        assertRefused("PAYMENT_INTERRUPTED", () -> pay(TEST_CARD_APPROVED, BEFORE));

        assertRefused(
                "PAYMENT_INTERRUPTED",
                () -> checkouts.pay(rider, checkoutId, List.of(busRide), fingerprint, TEST_CARD_APPROVED, AFTER));
    }

    /** BKG-02: a good card is not called declined because the attempt was given up at the same moment. */
    @Test
    void aClosedAttemptIsNotADeclineAndCanBeRetried() {
        doAnswer(charge -> {
                    provider.close(charge.getArgument(0));
                    return charge.callRealMethod();
                })
                .doCallRealMethod()
                .when(provider)
                .charge(any(), any(), any());
        assertRefused("PAYMENT_INTERRUPTED", () -> pay(TEST_CARD_APPROVED, BEFORE));
        assertThat(chargedInCents()).isZero();

        pay(TEST_CARD_APPROVED, BEFORE);

        assertBookedAndChargedOnce();
    }

    /** BKG-04: the job read a free booking as pending, but its own request confirmed it first. */
    @Test
    void finishingAConfirmedFreeTripKeepsIt() {
        jdbc.sql("UPDATE operator_fares SET amount_cents = 0").update();
        Booking pending = bookings.savePending(rider, checkoutId, checkouts.open(List.of(busRide), BEFORE), BEFORE);
        bookings.confirm(pending, BEFORE);

        assertThat(checkouts.finish(pending, BEFORE)).get().extracting(Booking::status).isEqualTo(BookingStatus.CONFIRMED);
    }

    /** BKG-02: one that can't be finished yet doesn't keep the others waiting. */
    @Test
    void theJobGoesOnAfterAFailure() {
        doThrow(new IllegalStateException("No answer")).when(provider).charge(any(), any(), any());
        assertRefused("PAYMENT_INTERRUPTED", () -> pay(TEST_CARD_APPROVED, BEFORE));
        rider = rider("kim@example.com");
        assertRefused("PAYMENT_INTERRUPTED", () -> pay(TEST_CARD_APPROVED, BEFORE));
        doThrow(new IllegalStateException("No answer")).doCallRealMethod().when(provider).close(any());

        unfinishedPayments.finishAll(BEFORE.plusSeconds(121));
        assertThat(rowsIn("bookings")).isEqualTo(1);

        unfinishedPayments.finishAll(BEFORE.plusSeconds(181));
        assertNothingSaved();
    }

    /** BKG-04: declined in one request while another one pays. The rider was charged, so both get the booking. */
    @Test
    void aDeclineWhileAnotherRequestPaysReturnsTheBooking() {
        doAnswer(declined -> {
                    // Between the decline and its answer, the other request charges the same key.
                    assertThat(provider.charge(declined.getArgument(0), Money.usd(200), TEST_CARD_APPROVED))
                            .isEqualTo(ChargeResult.APPROVED);
                    return ChargeResult.DECLINED;
                })
                .doCallRealMethod()
                .when(provider)
                .charge(any(), any(), eq(TEST_CARD_DECLINED));

        assertThat(pay(TEST_CARD_DECLINED, BEFORE).status()).isEqualTo(BookingStatus.CONFIRMED);

        assertBookedAndChargedOnce();
    }

    /** BKG-04: the rider looked again at a trip that had changed, and pays with the same checkout ID. */
    @Test
    void anInterruptedAttemptMakesRoomForTheChangedTrip() {
        doThrow(new IllegalStateException("No answer")).doCallRealMethod().when(provider).charge(any(), any(), any());
        assertRefused("PAYMENT_INTERRUPTED", () -> pay(TEST_CARD_APPROVED, BEFORE));
        jdbc.sql("UPDATE operator_fares SET amount_cents = 250").update();

        assertThat(pay(TEST_CARD_APPROVED, BEFORE).total()).isEqualTo(Money.usd(250));

        assertThat(rowsIn("bookings")).isEqualTo(1);
        assertThat(chargedInCents()).isEqualTo(250);
    }

    /** BKG-04: the same, but the first attempt did charge. The new price must not be charged on top. */
    @Test
    void aChargedAttemptIsNotReplacedByTheChangedTrip() {
        doAnswer(charge -> {
                    charge.callRealMethod();
                    throw new IllegalStateException("No answer");
                })
                .doCallRealMethod()
                .when(provider)
                .charge(any(), any(), any());
        assertRefused("PAYMENT_INTERRUPTED", () -> pay(TEST_CARD_APPROVED, BEFORE));
        jdbc.sql("UPDATE operator_fares SET amount_cents = 250").update();

        assertRefused("CHECKOUT_ALREADY_USED", () -> pay(TEST_CARD_APPROVED, BEFORE));

        assertBookedAndChargedOnce();
    }

    /** SET-01: the rate on the day of booking, not on the day of travel. */
    @Test
    void theRateInForceWhenBookingApplies() {
        commissionRates.save(new CommissionRate(MONDAY, 800));
        Instant sunday = Instant.parse("2027-01-03T17:00:00Z");

        assertThat(checkouts.open(List.of(busRide), sunday).platformFee()).isEqualTo(Money.usd(20));
        assertThat(checkouts.open(List.of(busRide), BEFORE).platformFee()).isEqualTo(Money.usd(16));
        assertThat(pay(TEST_CARD_APPROVED, sunday).commissionBasisPoints()).isEqualTo(1000);
    }

    /** BKG-04: a reused ID must not make another trip look booked. */
    @Test
    void theSameCheckoutForAnotherTripIsRefused() {
        pay(TEST_CARD_APPROVED, BEFORE);
        RideId nextWeek = new RideId(busRide.tripId(), MONDAY.plusWeeks(1), 1, 2);
        String fingerprint = checkouts.open(List.of(nextWeek), BEFORE).fingerprint();

        assertRefused(
                "CHECKOUT_ALREADY_USED",
                () -> checkouts.pay(rider, checkoutId, List.of(nextWeek), fingerprint, TEST_CARD_APPROVED, BEFORE));

        assertThat(rowsIn("bookings")).isEqualTo(1);
    }

    /** BKG-04: another rider with the same ID never gets this rider's booking. */
    @Test
    void anotherRidersCheckoutIsSeparate() {
        Booking first = pay(TEST_CARD_APPROVED, BEFORE);
        rider = rider("kim@example.com");

        Booking second = pay(TEST_CARD_APPROVED, BEFORE);

        assertThat(second.reference()).isNotEqualTo(first.reference());
        assertThat(second.riderId()).isEqualTo(rider);
        assertThat(rowsIn("payments")).isEqualTo(2);
    }

    /** BKG-02: a free shuttle has nothing to charge, and providers refuse an amount of zero. */
    @Test
    void aFreeTripIsBookedWithoutAPayment() {
        jdbc.sql("UPDATE operator_fares SET amount_cents = 0").update();

        Booking booking = pay(TEST_CARD_APPROVED, BEFORE);

        assertThat(booking.total()).isEqualTo(Money.usd(0));
        verify(provider, never()).charge(any(), any(), any());
        assertThat(rowsIn("payments")).isZero();
    }

    private Booking pay(PaymentMethod method, Instant now) {
        String fingerprint = checkouts.open(List.of(busRide), now).fingerprint();
        return checkouts.pay(rider, checkoutId, List.of(busRide), fingerprint, method, now);
    }

    /** What the provider has taken, whatever our own tables say. */
    private long chargedInCents() {
        return jdbc.sql("SELECT coalesce(sum(amount_cents), 0) FROM mock_provider_charges").query(Long.class).single();
    }

    private void assertBookedAndChargedOnce() {
        assertThat(rowsIn("bookings")).isEqualTo(1);
        assertThat(rowsIn("bookings WHERE status = 'CONFIRMED'")).isEqualTo(1);
        assertThat(rowsIn("payments WHERE amount_cents = 200")).isEqualTo(1);
        assertThat(chargedInCents()).isEqualTo(200);
    }

    private void assertNothingCharged() {
        verify(provider, never()).charge(any(), any(), any());
        assertNothingSaved();
    }

    private void assertNothingSaved() {
        for (String table : List.of("bookings", "booking_legs", "payments")) {
            assertThat(rowsIn(table)).as(table).isZero();
        }
    }

    private static void assertRefused(String code, ThrowingCallable request) {
        assertThatThrownBy(request)
                .isInstanceOfSatisfying(RequestRefusedException.class, e -> assertThat(e.code())
                        .isEqualTo(code));
    }

    private long rider(String email) {
        return users.save(new NewUser("Sam", email, "correct horse battery", Role.RIDER)).orElseThrow().id();
    }

    private long operator(String name, long cents) {
        long id = operators.save(new NewOperator(name, Set.of(BUS), "info@operator.example")).id();
        fares.save(new OperatorFare(id, LocalDate.of(2020, 1, 1), Money.usd(cents)));
        return id;
    }

    private long trip(long operatorId, List<Long> stopIds, Integer... stopMinutes) {
        long route = routes.save(new NewRoute(operatorId, BUS, stopIds)).id();
        return trips.save(new NewScheduledTrip(route, EnumSet.allOf(DayOfWeek.class), List.of(stopMinutes))).id();
    }
}
