package com.farebridge.planning;

import com.farebridge.network.Stop;
import com.farebridge.network.StopSummary;
import com.farebridge.network.TransportMode;
import com.farebridge.network.TripStart;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** Finds the trips that go from one stop to another (PLN-03), and one of them again (BKG-03). */
@Repository
class RideRepository {

    private final JdbcClient jdbc;

    RideRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /** One run of a trip: which one, and the day it starts. */
    private record Run(long tripId, LocalDate startDate) {

        static Run of(Ride ride) {
            return new Run(ride.id().tripId(), ride.id().startDate());
        }
    }

    /**
     * Rides of active operators that leave {@code from} in the window, and reach {@code to} later on the same
     * trip. The window must be shorter than a day.
     *
     * <p>A loop can pass a stop more than once. Each trip is still listed once, with the earliest arrival,
     * and the latest departure that makes it.
     */
    List<Ride> findDirect(Stop from, Stop to, SearchWindow window) {
        Set<Run> listed = new HashSet<>();
        return findCandidates(from, to, window).stream()
                .filter(ride -> window.includes(ride.departure()))
                // The best way to ride each run comes first.
                .filter(ride -> listed.add(Run.of(ride)))
                .toList();
    }

    /**
     * Every run that could leave in the window, and some that don't. Only {@link TripStart} knows local times, so
     * that PostgreSQL, which has its own time zone data and another rule for the hour that the clocks repeat, can't
     * disagree with it.
     */
    private List<Ride> findCandidates(Stop from, Stop to, SearchWindow window) {
        // Going back from the window by the minutes to the rider's stop gives the day on which the trip started,
        // in UTC. The local day can be one earlier or later, and the window can reach one day more, so this takes
        // the days from one before to two after. PostgreSQL's arrays start at 1, as do its ISO day numbers, with
        // Monday first.
        return jdbc.sql("""
                        SELECT t.id AS trip_id, start.date AS start_date,
                            first_time.minutes AS start_minutes, first_stop.time_zone AS start_time_zone,
                            board.position AS board_position, board.minutes AS board_minutes,
                            alight.position AS alight_position, alight.minutes AS alight_minutes,
                            o.id AS operator_id, o.name AS operator_name, r.mode
                        FROM route_stops origin
                            JOIN route_stops destination
                                ON destination.route_id = origin.route_id AND destination.position > origin.position
                            JOIN routes r ON r.id = origin.route_id
                            JOIN operators o ON o.id = r.operator_id
                            JOIN route_stops first_place ON first_place.route_id = r.id AND first_place.position = 1
                            JOIN stops first_stop ON first_stop.id = first_place.stop_id
                            JOIN scheduled_trips t ON t.route_id = r.id
                            JOIN stop_times first_time ON first_time.trip_id = t.id AND first_time.position = 1
                            JOIN stop_times board ON board.trip_id = t.id AND board.position = origin.position
                            JOIN stop_times alight ON alight.trip_id = t.id AND alight.position = destination.position
                            CROSS JOIN generate_series(-1, 2) AS day (number)
                            CROSS JOIN LATERAL (SELECT CAST(
                                CAST(:windowStartUtc AS timestamp) - board.minutes * INTERVAL '1 minute' AS date)
                                    + day.number) AS start (date)
                        WHERE origin.stop_id = :from
                          AND destination.stop_id = :to
                          AND o.status = 'ACTIVE'
                          AND (ARRAY[t.runs_monday, t.runs_tuesday, t.runs_wednesday, t.runs_thursday,
                                     t.runs_friday, t.runs_saturday, t.runs_sunday])[EXTRACT(ISODOW FROM start.date)]
                        ORDER BY t.id, start.date, alight.minutes, board.minutes DESC""")
                .param("windowStartUtc", window.from().withOffsetSameInstant(ZoneOffset.UTC).toLocalDateTime())
                .param("from", from.id())
                .param("to", to.id())
                .query((row, n) -> toRide(row, from.summary(), to.summary()))
                .list();
    }

    /** Empty if the trip doesn't start on that date or go that way, or its operator isn't active. */
    Optional<Ride> findById(RideId id) {
        return jdbc.sql("""
                        SELECT t.id AS trip_id, CAST(:startDate AS date) AS start_date,
                            first_time.minutes AS start_minutes, first_stop.time_zone AS start_time_zone,
                            board.position AS board_position, board.minutes AS board_minutes,
                            alight.position AS alight_position, alight.minutes AS alight_minutes,
                            from_stop.id AS from_id, from_stop.name AS from_name,
                            from_stop.description AS from_description, from_stop.time_zone AS from_time_zone,
                            to_stop.id AS to_id, to_stop.name AS to_name,
                            to_stop.description AS to_description, to_stop.time_zone AS to_time_zone,
                            o.id AS operator_id, o.name AS operator_name, r.mode
                        FROM scheduled_trips t
                            JOIN routes r ON r.id = t.route_id
                            JOIN operators o ON o.id = r.operator_id
                            JOIN route_stops first_place ON first_place.route_id = r.id AND first_place.position = 1
                            JOIN stops first_stop ON first_stop.id = first_place.stop_id
                            JOIN stop_times first_time ON first_time.trip_id = t.id AND first_time.position = 1
                            JOIN stop_times board ON board.trip_id = t.id AND board.position = :board
                            JOIN stop_times alight ON alight.trip_id = t.id AND alight.position = :alight
                            JOIN route_stops origin ON origin.route_id = r.id AND origin.position = board.position
                            JOIN route_stops destination
                                ON destination.route_id = r.id AND destination.position = alight.position
                            JOIN stops from_stop ON from_stop.id = origin.stop_id
                            JOIN stops to_stop ON to_stop.id = destination.stop_id
                        WHERE t.id = :tripId
                          AND board.position < alight.position
                          AND o.status = 'ACTIVE'
                          AND (ARRAY[t.runs_monday, t.runs_tuesday, t.runs_wednesday, t.runs_thursday,
                                     t.runs_friday, t.runs_saturday, t.runs_sunday])[:day]""")
                .param("tripId", id.tripId())
                .param("startDate", id.startDate())
                .param("board", id.boardPosition())
                .param("alight", id.alightPosition())
                .param("day", id.startDate().getDayOfWeek().getValue())
                .query((row, n) -> toRide(row, toStop(row, "from"), toStop(row, "to")))
                .optional();
    }

    private static StopSummary toStop(ResultSet row, String prefix) throws SQLException {
        return new StopSummary(
                row.getLong(prefix + "_id"),
                row.getString(prefix + "_name"),
                row.getString(prefix + "_description"),
                ZoneId.of(row.getString(prefix + "_time_zone")));
    }

    private static Ride toRide(ResultSet row, StopSummary from, StopSummary to) throws SQLException {
        LocalDate startDate = row.getObject("start_date", LocalDate.class);
        TripStart start =
                new TripStart(startDate, row.getInt("start_minutes"), ZoneId.of(row.getString("start_time_zone")));
        OffsetDateTime departure = start.timeAt(row.getInt("board_minutes"), from.timeZone());
        OffsetDateTime arrival = start.timeAt(row.getInt("alight_minutes"), to.timeZone());
        return new Ride(
                new RideId(
                        row.getLong("trip_id"), startDate, row.getInt("board_position"), row.getInt("alight_position")),
                new OperatorSummary(row.getLong("operator_id"), row.getString("operator_name")),
                TransportMode.valueOf(row.getString("mode")),
                from,
                to,
                departure,
                arrival);
    }
}
