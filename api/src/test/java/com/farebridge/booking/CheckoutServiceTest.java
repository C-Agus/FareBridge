package com.farebridge.booking;

import static com.farebridge.network.TransportMode.BUS;
import static com.farebridge.payment.PaymentMethod.TEST_CARD_APPROVED;
import static com.farebridge.payment.PaymentMethod.TEST_CARD_DECLINED;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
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
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.dao.DataAccessException;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/** BKG-01, BKG-02 and BKG-04, at moments that the test chooses. */
@ExtendWith(OutputCaptureExtension.class)
class CheckoutServiceTest extends NetworkTest {

    private static final LocalDate MONDAY = LocalDate.of(2027, 1, 4);
    /** When the bus leaves Home: 9:05 in Eastern Time. */
    private static final Instant DEPARTURE = Instant.parse("2027-01-04T14:05:00Z");

    private static final Instant BEFORE = DEPARTURE.minusSeconds(60);
    private static final Instant AFTER = DEPARTURE.plusSeconds(60);

    private static final String UNSAVED_CHARGE = "A rider may have been charged without a booking";

    @Autowired
    CheckoutService checkouts;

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
        verify(provider).charge(rider + "-" + checkoutId, Money.usd(200), TEST_CARD_APPROVED);
        assertThat(rowsIn("payments")).isEqualTo(1);
        assertThat(rowsIn("payments WHERE booking_id = " + booking.id() + " AND amount_cents = 200 AND currency = 'USD'"
                        + " AND charge_key = '" + rider + "-" + checkoutId + "'"))
                .isEqualTo(1);
    }

    /** BKG-02, criterion 2. The same checkout can be tried again. */
    @Test
    void aDeclinedChargeWritesNothingAndCanBeRetried(CapturedOutput log) {
        assertRefused("PAYMENT_DECLINED", () -> pay(TEST_CARD_DECLINED, BEFORE));
        assertNothingSaved();
        assertThat(log).doesNotContain(UNSAVED_CHARGE);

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

    /** BKG-04, criterion 1, at the same moment: without waiting, several would find no booking and charge. */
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
        verify(provider, times(1)).charge(any(), any(), any());
        assertThat(rowsIn("bookings")).isEqualTo(1);
        assertThat(rowsIn("payments")).isEqualTo(1);
    }

    /** BKG-02: the charge comes last, so a booking that can't be saved costs nothing. */
    @Test
    void aFailureToSaveChargesNothing() {
        jdbc.sql("ALTER TABLE payments RENAME TO payments_away").update();
        try {
            assertThatExceptionOfType(DataAccessException.class).isThrownBy(() -> pay(TEST_CARD_APPROVED, BEFORE));
        } finally {
            jdbc.sql("ALTER TABLE payments_away RENAME TO payments").update();
        }

        assertNothingCharged();
    }

    /** BKG-04: if only the commit fails, the log says who was charged, and a repeat uses the same charge. */
    @Test
    void aRepeatAfterAFailedCommitUsesTheSameCharge(CapturedOutput log) {
        doAnswer(charge -> {
                    TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                        @Override
                        public void beforeCommit(boolean readOnly) {
                            throw new IllegalStateException("The commit failed");
                        }
                    });
                    return true;
                })
                .doCallRealMethod()
                .when(provider)
                .charge(any(), any(), any());

        assertThatIllegalStateException().isThrownBy(() -> pay(TEST_CARD_APPROVED, BEFORE));

        assertNothingSaved();
        assertThat(log).contains(UNSAVED_CHARGE + ". Charge key: " + rider + "-" + checkoutId + ", amount: Money[cents=200");

        pay(TEST_CARD_APPROVED, BEFORE);

        verify(provider, times(2)).charge(rider + "-" + checkoutId, Money.usd(200), TEST_CARD_APPROVED);
        assertThat(rowsIn("bookings")).isEqualTo(1);
        assertThat(rowsIn("payments")).isEqualTo(1);
    }

    /** BKG-02: such as a timeout, after which nobody knows whether the rider was charged. */
    @Test
    void aProviderThatFailsBooksNothingAndIsLogged(CapturedOutput log) {
        doThrow(new IllegalStateException("No answer")).when(provider).charge(any(), any(), any());

        assertThatIllegalStateException().isThrownBy(() -> pay(TEST_CARD_APPROVED, BEFORE));

        assertNothingSaved();
        assertThat(log).contains(UNSAVED_CHARGE);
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
