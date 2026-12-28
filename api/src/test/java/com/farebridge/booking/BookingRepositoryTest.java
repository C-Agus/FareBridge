package com.farebridge.booking;

import static com.farebridge.network.TransportMode.BUS;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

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
import com.farebridge.planning.Itineraries;
import com.farebridge.planning.Itinerary;
import com.farebridge.planning.RideId;
import java.time.DayOfWeek;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;

/** BKG-03: a booking keeps what was sold. SET-01: it also keeps the commission rate. */
class BookingRepositoryTest extends NetworkTest {

    private static final LocalDate FARES_FROM = LocalDate.of(2020, 1, 1);
    private static final Instant NOW = Instant.parse("2026-10-15T16:00:00Z");

    // 2027-01-04 is a Monday.
    private static final LocalDate MONDAY = LocalDate.of(2027, 1, 4);

    @Autowired
    BookingRepository bookings;

    @Autowired
    Itineraries itineraries;

    @Autowired
    CommissionRateRepository commissionRates;

    @Autowired
    UserRepository users;

    private long rider;
    private long bus;

    @BeforeEach
    void saveARiderAndAnOperator() {
        rider = users.save(new NewUser("Sam", "sam@example.com", "correct horse battery", Role.RIDER))
                .orElseThrow()
                .id();
        bus = operator("City Bus", 200);
    }

    /** BKG-03, criterion 1. */
    @Test
    void aLaterFareChangeDoesNotChangeTheBooking() {
        long trip = trip(bus, List.of(stop("A"), stop("B")), 540, 550);
        Booking booked = book(new RideId(trip, MONDAY, 1, 2));

        fares.save(new OperatorFare(bus, MONDAY, Money.usd(999)));
        jdbc.sql("UPDATE operator_fares SET amount_cents = 999").update();

        Booking found = bookings.findById(booked.id()).orElseThrow();
        assertThat(found).isEqualTo(booked);
        assertThat(found.legs()).extracting(BookedLeg::fare).containsExactly(Money.usd(200));
        assertThat(found.total()).isEqualTo(Money.usd(200));
    }

    /** BKG-03: a new timetable or time zone doesn't change what was sold either (D21). */
    @Test
    void aLaterScheduleChangeDoesNotChangeTheBooking() {
        long trip = trip(bus, List.of(stop("A"), stop("B")), 540, 550);
        Booking booked = book(new RideId(trip, MONDAY, 1, 2));

        jdbc.sql("UPDATE stop_times SET minutes = 560 WHERE position = 2").update();
        jdbc.sql("UPDATE stops SET time_zone = 'America/Chicago'").update();

        assertThat(bookings.findById(booked.id())).contains(booked);
    }

    /** BKG-03, criterion 2, with everything that a leg records. */
    @Test
    void aTwoLegItineraryBecomesTwoLegsInTravelOrder() {
        long home = stop("Home");
        long transfer = stop("Transfer Stop");
        long clinic = stop("Clinic");
        long shuttle = operator("Shuttle", 150);
        // The second leg's trip is saved first, so the order can't come from the IDs.
        long second = trip(shuttle, List.of(transfer, clinic), 566, 579);
        long first = trip(bus, List.of(home, transfer), 545, 560);

        Booking booking = book(new RideId(first, MONDAY, 1, 2), new RideId(second, MONDAY, 1, 2));

        assertThat(booking.riderId()).isEqualTo(rider);
        assertThat(booking.bookedAt()).isEqualTo(NOW);
        assertThat(booking.legs())
                .containsExactly(
                        new BookedLeg(
                                bus,
                                first,
                                MONDAY,
                                home,
                                transfer,
                                eastern("2027-01-04T09:05-05:00"),
                                eastern("2027-01-04T09:20-05:00"),
                                Money.usd(200)),
                        new BookedLeg(
                                shuttle,
                                second,
                                MONDAY,
                                transfer,
                                clinic,
                                eastern("2027-01-04T09:26-05:00"),
                                eastern("2027-01-04T09:39-05:00"),
                                Money.usd(150)));
        assertThat(booking.total()).isEqualTo(Money.usd(350));
    }

    /** BKG-03, criterion 3. */
    @Test
    void eachBookingHasItsOwnTravelDate() {
        long trip = trip(bus, List.of(stop("A"), stop("B")), 540, 550);

        Booking first = book(new RideId(trip, MONDAY, 1, 2));
        Booking second = book(new RideId(trip, MONDAY.plusWeeks(1), 1, 2));

        assertThat(first.legs()).extracting(BookedLeg::travelDate).containsExactly(MONDAY);
        assertThat(second.legs()).extracting(BookedLeg::travelDate).containsExactly(MONDAY.plusWeeks(1));
    }

    /** BKG-03, criterion 4. The trip leaves the first stop on Friday at 23:50, and the rider's at 00:10. */
    @Test
    void aRideAfterMidnightKeepsBothDates() {
        LocalDate friday = LocalDate.of(2027, 1, 8);
        long trip = trip(bus, List.of(stop("A"), stop("B"), stop("C")), 1430, 1450, 1460);

        BookedLeg leg = book(new RideId(trip, friday, 2, 3)).legs().getFirst();

        assertThat(leg.travelDate()).isEqualTo(friday.plusDays(1));
        assertThat(leg.tripStartDate()).isEqualTo(friday);
    }

    /** BKG-03, criterion 5. */
    @Test
    void eachTimeIsInTheTimeZoneOfItsStop() {
        long trip = trip(bus, List.of(stop("Tallahassee"), stop("Pensacola", CENTRAL)), 540, 720);

        BookedLeg leg = book(new RideId(trip, MONDAY, 1, 2)).legs().getFirst();

        assertThat(leg.departure()).isEqualTo(eastern("2027-01-04T09:00-05:00"));
        assertThat(leg.arrival())
                .isEqualTo(new BookedTime(OffsetDateTime.parse("2027-01-04T11:00-06:00"), ZoneId.of(CENTRAL)));
    }

    /** BKG-03, criterion 6. Clocks go back on 7 November 2027. The trip passes B and C an hour apart, both at 1:30. */
    @Test
    void theTwoHalfPastOnesAreAnHourApart() {
        LocalDate saturday = LocalDate.of(2027, 11, 6);
        long trip = trip(bus, List.of(stop("A"), stop("B"), stop("C"), stop("D")), 1380, 1530, 1590, 1600);

        BookedTime first = departure(book(new RideId(trip, saturday, 2, 4)));
        BookedTime second = departure(book(new RideId(trip, saturday, 3, 4)));

        assertThat(first).isEqualTo(eastern("2027-11-07T01:30-04:00"));
        assertThat(second).isEqualTo(eastern("2027-11-07T01:30-05:00"));
        assertThat(Duration.between(first.time(), second.time())).isEqualTo(Duration.ofHours(1));
    }

    /**
     * SET-01, both criteria: 10% until 31 October, 8% from 1 November. The last row is 23:30 on 31 October in Central
     * Time.
     */
    @ParameterizedTest
    @CsvSource({"2026-10-15T12:00:00-04:00, 1000", "2026-10-31T23:30:00-05:00, 800"})
    void aBookingKeepsTheRateInForceWhenItWasMade(OffsetDateTime bookedAt, int basisPoints) {
        commissionRates.save(new CommissionRate(LocalDate.of(2026, 11, 1), 800));
        long trip = trip(bus, List.of(stop("A", CENTRAL), stop("B", CENTRAL)), 540, 550);

        Booking booking =
                save(itinerary(new RideId(trip, MONDAY, 1, 2)), bookedAt.toInstant());
        jdbc.sql("UPDATE commission_rates SET rate_basis_points = 1").update();
        try {
            assertThat(bookings.findById(booking.id()).orElseThrow().commissionBasisPoints())
                    .isEqualTo(basisPoints);
        } finally {
            jdbc.sql("UPDATE commission_rates SET rate_basis_points = 1000").update();
        }
    }

    /** BKG-03: all of it or nothing. */
    @Test
    void aBookingThatFailsHalfwayLeavesNothing() {
        long trip = trip(bus, List.of(stop("A"), stop("B")), 540, 550);
        Itinerary itinerary = itinerary(new RideId(trip, MONDAY, 1, 2));
        jdbc.sql("TRUNCATE scheduled_trips CASCADE").update(); // Fails on the leg, after the booking itself.

        assertThatExceptionOfType(DataIntegrityViolationException.class)
                .isThrownBy(() -> save(itinerary, NOW))
                .withMessageContaining("\"booking_legs_trip_fkey\"");
        assertThat(rowsIn("bookings")).isZero();
    }

    @Test
    void anUnknownBookingIsNotFound() {
        assertThat(bookings.findById(1)).isEmpty();
    }

    @Test
    void thereIsNoBookingWithoutLegs() {
        assertThatIllegalArgumentException().isThrownBy(() -> new Booking(
                1, "K7QF2MXT", BookingStatus.CONFIRMED, rider, UUID.randomUUID(), "", NOW, 1000, List.of()));
    }

    /** BKG-03: the database refuses these too. Each row changes one thing in a good leg. */
    @ParameterizedTest
    @CsvSource({
        "booking_id = 99, booking_legs_booking_fkey",
        "position = 0, booking_legs_position_from_one",
        "operator_id = 99, booking_legs_operator_fkey",
        "from_stop_id = 99, booking_legs_from_stop_fkey",
        "to_stop_id = 99, booking_legs_to_stop_fkey",
        "arrives_at = departs_at, booking_legs_arrives_after_departure",
        "departure_local = departure_local + INTERVAL '1 day', booking_legs_departure_agrees",
        "arrival_local = arrival_local - INTERVAL '1 day', booking_legs_arrival_agrees",
        "fare_cents = -1, booking_legs_fare_not_negative",
        "currency = 'EUR', booking_legs_currency_supported"
    })
    void rejectsBadLegs(String change, String rejectedBy) {
        book(new RideId(trip(bus, List.of(stop("A"), stop("B")), 540, 550), MONDAY, 1, 2));

        assertRejected("UPDATE booking_legs SET " + change, rejectedBy);
    }

    /** BKG-03, criterion 2: otherwise the travel order would be undefined. */
    @Test
    void rejectsTwoLegsAtOnePosition() {
        long a = stop("A");
        long b = stop("B");
        long out = trip(bus, List.of(a, b), 540, 550);
        long back = trip(bus, List.of(b, a), 560, 570);
        book(new RideId(out, MONDAY, 1, 2), new RideId(back, MONDAY, 1, 2));

        assertRejected("UPDATE booking_legs SET position = 1 WHERE position = 2", "booking_legs_pkey");
    }

    @ParameterizedTest
    @CsvSource({
        "rider_id = 99, bookings_rider_fkey",
        "reference = 'K7QF2MX', bookings_reference_shape",
        "reference = 'K7QF2MXO', bookings_reference_shape",
        "status = 'PAID', bookings_status_known",
        "checkout_fingerprint = 'x', bookings_fingerprint_shape",
        "commission_basis_points = -1, bookings_commission_range",
        "commission_basis_points = 10001, bookings_commission_range"
    })
    void rejectsBadBookings(String change, String rejectedBy) {
        book(new RideId(trip(bus, List.of(stop("A"), stop("B")), 540, 550), MONDAY, 1, 2));

        assertRejected("UPDATE bookings SET " + change, rejectedBy);
    }

    /** BKG-02 and BKG-04. Each row changes one thing in a good payment. */
    @ParameterizedTest
    @CsvSource({
        "booking_id = 99, payments_booking_fkey",
        "amount_cents = 0, payments_amount_positive",
        "currency = 'EUR', payments_currency_supported"
    })
    void rejectsBadPayments(String change, String rejectedBy) {
        Booking booking = book(new RideId(trip(bus, List.of(stop("A"), stop("B")), 540, 550), MONDAY, 1, 2));
        bookings.savePayment(booking, "charge-1", NOW);

        assertRejected("UPDATE payments SET " + change, rejectedBy);
    }

    /** BKG-04: whatever the API does, a booking is paid for once, and a charge pays for one booking. */
    @Test
    void rejectsASecondPayment() {
        long trip = trip(bus, List.of(stop("A"), stop("B")), 540, 550);
        Booking first = book(new RideId(trip, MONDAY, 1, 2));
        Booking second = book(new RideId(trip, MONDAY, 1, 2));
        bookings.savePayment(first, "charge-1", NOW);

        assertThatExceptionOfType(DataIntegrityViolationException.class)
                .isThrownBy(() -> bookings.savePayment(first, "charge-2", NOW))
                .withMessageContaining("\"payments_booking_key\"");
        assertThatExceptionOfType(DataIntegrityViolationException.class)
                .isThrownBy(() -> bookings.savePayment(second, "charge-1", NOW))
                .withMessageContaining("\"payments_charge_key_key\"");
    }

    /** BKG-04: the database also refuses a second booking for one checkout, and a reference that is taken. */
    @Test
    void rejectsASecondBookingForOneCheckout() {
        long trip = trip(bus, List.of(stop("A"), stop("B")), 540, 550);
        book(new RideId(trip, MONDAY, 1, 2));
        book(new RideId(trip, MONDAY, 1, 2));

        assertRejected(
                "UPDATE bookings SET checkout_id = (SELECT checkout_id FROM bookings WHERE id = 1)",
                "bookings_checkout_key");
        assertRejected("UPDATE bookings SET reference = 'K7QF2MXT'", "bookings_reference_key");
    }

    private void assertRejected(String sql, String rejectedBy) {
        assertThatExceptionOfType(DataIntegrityViolationException.class)
                .isThrownBy(() -> jdbc.sql(sql).update())
                .withMessageContaining("\"" + rejectedBy + "\"");
    }

    private Booking book(RideId... rides) {
        return save(itinerary(rides), NOW);
    }

    private Booking save(Itinerary itinerary, Instant bookedAt) {
        Checkout checkout = Checkout.of(itinerary, commissionRates.findInForce(bookedAt));
        return bookings.save(rider, UUID.randomUUID(), checkout, bookedAt);
    }

    private Itinerary itinerary(RideId... rides) {
        return itineraries.find(List.of(rides)).orElseThrow();
    }

    private static BookedTime departure(Booking booking) {
        return booking.legs().getFirst().departure();
    }

    private static BookedTime eastern(String time) {
        return new BookedTime(OffsetDateTime.parse(time), ZoneId.of(EASTERN));
    }

    private long operator(String name, long cents) {
        long id = operators.save(new NewOperator(name, Set.of(BUS), "info@operator.example")).id();
        fares.save(new OperatorFare(id, FARES_FROM, Money.usd(cents)));
        return id;
    }

    /** Runs every day. */
    private long trip(long operatorId, List<Long> stopIds, Integer... stopMinutes) {
        long route = routes.save(new NewRoute(operatorId, BUS, stopIds)).id();
        return trips.save(new NewScheduledTrip(route, EnumSet.allOf(DayOfWeek.class), List.of(stopMinutes)))
                .id();
    }
}
