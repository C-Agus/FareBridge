package com.farebridge.booking;

import com.farebridge.commission.CommissionRateRepository;
import com.farebridge.money.Money;
import com.farebridge.planning.Itinerary;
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
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

/** Stores bookings, each with a copy of what was sold (BKG-03). */
@Repository
public class BookingRepository {

    private final JdbcClient jdbc;
    private final CommissionRateRepository commissionRates;

    BookingRepository(JdbcClient jdbc, CommissionRateRepository commissionRates) {
        this.jdbc = jdbc;
        this.commissionRates = commissionRates;
    }

    /**
     * Saves the booking and all its legs together, or nothing.
     *
     * @param bookedAt also decides the commission rate (SET-01)
     */
    @Transactional
    public Booking save(long riderId, Itinerary itinerary, Instant bookedAt) {
        long id = jdbc.sql("""
                        INSERT INTO bookings (rider_id, booked_at, commission_basis_points)
                        VALUES (:riderId, :bookedAt, :commission)
                        RETURNING id""")
                .param("riderId", riderId)
                .param("bookedAt", bookedAt.atOffset(ZoneOffset.UTC))
                .param("commission", commissionRates.findInForce(bookedAt).basisPoints())
                .query(Long.class)
                .single();
        int position = 1;
        for (Leg leg : itinerary.legs()) {
            insertLeg(id, position++, leg);
        }
        return findById(id).orElseThrow();
    }

    public Optional<Booking> findById(long id) {
        // First, because a query inside another one would need a second connection.
        List<BookedLeg> legs = findLegs(id);
        return jdbc.sql("SELECT * FROM bookings WHERE id = :id")
                .param("id", id)
                .query((row, n) -> new Booking(
                        row.getLong("id"),
                        row.getLong("rider_id"),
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
