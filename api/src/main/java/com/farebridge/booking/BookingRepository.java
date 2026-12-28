package com.farebridge.booking;

import com.farebridge.money.Money;
import com.farebridge.planning.Leg;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.Currency;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

/** Stores bookings, each with a copy of what was sold (BKG-03), and their payments (BKG-02). */
@Repository
public class BookingRepository {

    private final JdbcClient jdbc;

    BookingRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /** Until the end of the transaction, others that pay for the same checkout wait, so that each sees the one before. */
    void waitForOthers(long riderId, UUID checkoutId) {
        jdbc.sql("SELECT pg_advisory_xact_lock(hashtextextended(:checkout, 0))")
                .param("checkout", "checkout " + riderId + " " + checkoutId)
                .query((row, n) -> true)
                .single();
    }

    /** Saves the confirmed booking and all its legs together, or nothing. */
    @Transactional
    Booking save(long riderId, UUID checkoutId, Checkout checkout, Instant bookedAt) {
        long id = insertBooking(riderId, checkoutId, checkout, bookedAt);
        int position = 1;
        for (Leg leg : checkout.legs()) {
            insertLeg(id, position++, leg);
        }
        return findById(id).orElseThrow();
    }

    /** @param chargeKey finds the charge at the provider */
    void savePayment(Booking booking, String chargeKey, Instant paidAt) {
        jdbc.sql("""
                        INSERT INTO payments (booking_id, amount_cents, currency, charge_key, paid_at)
                        VALUES (:bookingId, :amountCents, :currency, :chargeKey, :paidAt)""")
                .param("bookingId", booking.id())
                .param("amountCents", booking.total().cents())
                .param("currency", booking.total().currency().getCurrencyCode())
                .param("chargeKey", chargeKey)
                .param("paidAt", paidAt.atOffset(ZoneOffset.UTC))
                .update();
    }

    private long insertBooking(long riderId, UUID checkoutId, Checkout checkout, Instant bookedAt) {
        // Two equal references are very unlikely. If it happens, the unique constraint refuses the booking, and the
        // rider's next attempt gets another one without paying again.
        return jdbc.sql("""
                        INSERT INTO bookings (reference, status, rider_id, checkout_id, checkout_fingerprint,
                            booked_at, commission_basis_points)
                        VALUES (:reference, :status, :riderId, :checkoutId, :fingerprint, :bookedAt, :commission)
                        RETURNING id""")
                .param("reference", BookingReference.random())
                .param("status", BookingStatus.CONFIRMED.name())
                .param("checkoutId", checkoutId)
                .param("fingerprint", checkout.fingerprint())
                .param("riderId", riderId)
                .param("bookedAt", bookedAt.atOffset(ZoneOffset.UTC))
                .param("commission", checkout.commissionBasisPoints())
                .query(Long.class)
                .single();
    }

    Optional<Booking> findByCheckout(long riderId, UUID checkoutId) {
        return jdbc.sql("SELECT id FROM bookings WHERE rider_id = :riderId AND checkout_id = :checkoutId")
                .param("riderId", riderId)
                .param("checkoutId", checkoutId)
                .query(Long.class)
                .optional()
                .flatMap(this::findById);
    }

    public Optional<Booking> findById(long id) {
        // First, because a query inside another one would need a second connection.
        List<BookedLeg> legs = findLegs(id);
        return jdbc.sql("SELECT * FROM bookings WHERE id = :id")
                .param("id", id)
                .query((row, n) -> new Booking(
                        row.getLong("id"),
                        row.getString("reference"),
                        BookingStatus.valueOf(row.getString("status")),
                        row.getLong("rider_id"),
                        row.getObject("checkout_id", UUID.class),
                        row.getString("checkout_fingerprint"),
                        row.getObject("booked_at", OffsetDateTime.class).toInstant(),
                        row.getInt("commission_basis_points"),
                        legs))
                .optional();
    }

    private void insertLeg(long bookingId, int position, Leg leg) {
        jdbc.sql("""
                        INSERT INTO booking_legs (booking_id, position, operator_id, trip_id, trip_start_date,
                            from_stop_id, to_stop_id, departs_at, departure_local, departure_time_zone,
                            arrives_at, arrival_local, arrival_time_zone, fare_cents, currency)
                        VALUES (:bookingId, :position, :operatorId, :tripId, :tripStartDate,
                            :fromStopId, :toStopId, :departsAt, :departureLocal, :departureTimeZone,
                            :arrivesAt, :arrivalLocal, :arrivalTimeZone, :fareCents, :currency)""")
                .param("bookingId", bookingId)
                .param("position", position)
                .param("operatorId", leg.operator().id())
                .param("tripId", leg.ride().tripId())
                .param("tripStartDate", leg.ride().startDate())
                .param("fromStopId", leg.from().id())
                .param("toStopId", leg.to().id())
                .param("departsAt", leg.departure())
                .param("departureLocal", leg.departure().toLocalDateTime())
                .param("departureTimeZone", leg.from().timeZone().getId())
                .param("arrivesAt", leg.arrival())
                .param("arrivalLocal", leg.arrival().toLocalDateTime())
                .param("arrivalTimeZone", leg.to().timeZone().getId())
                .param("fareCents", leg.fare().cents())
                .param("currency", leg.fare().currency().getCurrencyCode())
                .update();
    }

    private List<BookedLeg> findLegs(long bookingId) {
        return jdbc.sql("SELECT * FROM booking_legs WHERE booking_id = :bookingId ORDER BY position")
                .param("bookingId", bookingId)
                .query(BookingRepository::toLeg)
                .list();
    }

    private static BookedLeg toLeg(ResultSet row, int rowNumber) throws SQLException {
        return new BookedLeg(
                row.getLong("operator_id"),
                row.getLong("trip_id"),
                row.getObject("trip_start_date", LocalDate.class),
                row.getLong("from_stop_id"),
                row.getLong("to_stop_id"),
                toTime(row, "departs_at", "departure_local", "departure_time_zone"),
                toTime(row, "arrives_at", "arrival_local", "arrival_time_zone"),
                new Money(row.getLong("fare_cents"), Currency.getInstance(row.getString("currency"))));
    }

    /** The offset is the difference between the clock at the stop and UTC, so no time zone rules are needed. */
    private static BookedTime toTime(ResultSet row, String moment, String local, String timeZone) throws SQLException {
        LocalDateTime clock = row.getObject(local, LocalDateTime.class);
        LocalDateTime utc = row.getObject(moment, OffsetDateTime.class)
                .withOffsetSameInstant(ZoneOffset.UTC)
                .toLocalDateTime();
        ZoneOffset offset = ZoneOffset.ofTotalSeconds(
                (int) Duration.between(utc, clock).toSeconds());
        return new BookedTime(clock.atOffset(offset), ZoneId.of(row.getString(timeZone)));
    }
}
