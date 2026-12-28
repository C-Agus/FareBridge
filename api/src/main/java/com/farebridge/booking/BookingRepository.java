package com.farebridge.booking;

import com.farebridge.booking.Ticket.TicketLeg;
import com.farebridge.money.Money;
import com.farebridge.network.StopSummary;
import com.farebridge.network.TransportMode;
import com.farebridge.planning.Leg;
import com.farebridge.planning.OperatorSummary;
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

    /**
     * Saves the booking and all its legs together, or nothing. If the rider's checkout already has a booking, returns
     * that one instead, whatever its status. It waits if another request is just saving it.
     */
    @Transactional
    Booking savePending(long riderId, UUID checkoutId, Checkout checkout, Instant bookedAt) {
        // The other booking can be discarded between the insert and the search, and then there is room again.
        for (int attempt = 1; attempt <= 5; attempt++) {
            Optional<Long> id = insertBooking(riderId, checkoutId, checkout, bookedAt);
            if (id.isPresent()) {
                int position = 1;
                for (Leg leg : checkout.legs()) {
                    insertLeg(id.get(), position++, leg);
                }
            }
            Optional<Booking> booking = findByCheckout(riderId, checkoutId);
            if (booking.isPresent()) {
                return booking.get();
            }
        }
        throw new IllegalStateException("Other requests for checkout " + checkoutId + " keep getting in the way");
    }

    /** Confirms a booking that was charged, and records its payment (BKG-02). Does nothing if that has already happened. */
    @Transactional
    Booking confirm(Booking booking, Instant paidAt) {
        int confirmed = jdbc.sql("UPDATE bookings SET status = 'CONFIRMED' WHERE id = :id AND status = 'PENDING'")
                .param("id", booking.id())
                .update();
        if (confirmed == 1 && booking.total().cents() > 0) {
            jdbc.sql("""
                            INSERT INTO payments (booking_id, amount_cents, currency, paid_at)
                            VALUES (:bookingId, :amountCents, :currency, :paidAt)""")
                    .param("bookingId", booking.id())
                    .param("amountCents", booking.total().cents())
                    .param("currency", booking.total().currency().getCurrencyCode())
                    .param("paidAt", paidAt.atOffset(ZoneOffset.UTC))
                    .update();
        }
        return findById(booking.id())
                .orElseThrow(() -> new IllegalStateException("Booking " + booking.id() + " was discarded, not paid for"));
    }

    /** Deletes a booking that was never charged. A confirmed one stays. */
    @Transactional
    void discard(Booking booking) {
        boolean pending = jdbc.sql("SELECT id FROM bookings WHERE id = :id AND status = 'PENDING' FOR UPDATE")
                .param("id", booking.id())
                .query(Long.class)
                .optional()
                .isPresent();
        if (pending) {
            jdbc.sql("DELETE FROM booking_legs WHERE booking_id = :id").param("id", booking.id()).update();
            jdbc.sql("DELETE FROM bookings WHERE id = :id").param("id", booking.id()).update();
        }
    }

    List<Booking> findPending(Instant before) {
        return jdbc.sql("SELECT id FROM bookings WHERE status = 'PENDING' AND booked_at < :before ORDER BY booked_at")
                .param("before", before.atOffset(ZoneOffset.UTC))
                .query(Long.class)
                .list()
                .stream()
                .map(this::findById)
                .flatMap(Optional::stream)
                .toList();
    }

    /** Empty if the checkout already has a booking. */
    private Optional<Long> insertBooking(long riderId, UUID checkoutId, Checkout checkout, Instant bookedAt) {
        // Two equal references are very unlikely. If it happens, this fails before the rider is charged.
        return jdbc.sql("""
                        INSERT INTO bookings (reference, status, rider_id, checkout_id, checkout_fingerprint,
                            booked_at, commission_basis_points)
                        VALUES (:reference, 'PENDING', :riderId, :checkoutId, :fingerprint, :bookedAt, :commission)
                        ON CONFLICT ON CONSTRAINT bookings_checkout_key DO NOTHING
                        RETURNING id""")
                .param("reference", BookingReference.random())
                .param("checkoutId", checkoutId)
                .param("fingerprint", checkout.fingerprint())
                .param("riderId", riderId)
                .param("bookedAt", bookedAt.atOffset(ZoneOffset.UTC))
                .param("commission", checkout.commissionBasisPoints())
                .query(Long.class)
                .optional();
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
                        row.getObject("charge_key", UUID.class),
                        row.getObject("booked_at", OffsetDateTime.class).toInstant(),
                        row.getInt("commission_basis_points"),
                        legs))
                .optional();
    }

    /** Only the rider's own, and only if it was sold: a pending booking is no ticket. */
    Optional<Ticket> findTicket(long riderId, String reference) {
        List<TicketLeg> legs = jdbc.sql("""
                        SELECT leg.*, operator.name AS operator_name, route.mode,
                            origin.name AS from_name, origin.description AS from_description,
                            destination.name AS to_name, destination.description AS to_description
                        FROM bookings booking
                        JOIN booking_legs leg ON leg.booking_id = booking.id
                        JOIN operators operator ON operator.id = leg.operator_id
                        JOIN scheduled_trips trip ON trip.id = leg.trip_id
                        JOIN routes route ON route.id = trip.route_id
                        JOIN stops origin ON origin.id = leg.from_stop_id
                        JOIN stops destination ON destination.id = leg.to_stop_id
                        WHERE booking.reference = :reference AND booking.rider_id = :riderId
                            AND booking.status = 'CONFIRMED'
                        ORDER BY leg.position""")
                .param("reference", reference)
                .param("riderId", riderId)
                .query(BookingRepository::toTicketLeg)
                .list();
        return legs.isEmpty() ? Optional.empty() : Optional.of(new Ticket(reference, legs));
    }

    private static TicketLeg toTicketLeg(ResultSet row, int rowNumber) throws SQLException {
        BookedLeg leg = toLeg(row, rowNumber);
        return new TicketLeg(
                new OperatorSummary(leg.operatorId(), row.getString("operator_name")),
                TransportMode.valueOf(row.getString("mode")),
                new StopSummary(
                        leg.fromStopId(),
                        row.getString("from_name"),
                        row.getString("from_description"),
                        leg.departure().timeZone()),
                new StopSummary(
                        leg.toStopId(),
                        row.getString("to_name"),
                        row.getString("to_description"),
                        leg.arrival().timeZone()),
                leg.departure().time(),
                leg.arrival().time(),
                leg.fare());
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
