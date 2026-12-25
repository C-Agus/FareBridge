package com.farebridge.planning;

import com.farebridge.network.Stop;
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
import java.util.Set;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** Finds the trips that go from one stop to another (PLN-03). */
@Repository
class RideRepository {

    private final JdbcClient jdbc;

    RideRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /** One run of a trip: which one, and the day it starts. */
    private record Run(long tripId, LocalDate startDate) {}

    private record Candidate(Run run, Ride ride) {}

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
                .filter(candidate -> window.includes(candidate.ride().departure()))
                // The best way to ride each run comes first.
                .filter(candidate -> listed.add(candidate.run()))
                .map(Candidate::ride)
                .toList();
    }

    /**
     * Every run that could leave in the window, and some that don't. Only {@link TripStart} knows local times, so
     * that PostgreSQL, which has its own time zone data and another rule for the hour that the clocks repeat, can't
     * disagree with it.
     */
    private List<Candidate> findCandidates(Stop from, Stop to, SearchWindow window) {
        // Going back from the window by the minutes to the rider's stop gives the day on which the trip started,
        // in UTC. The local day can be one earlier or later, and the window can reach one day more, so this takes
        // the days from one before to two after. PostgreSQL's arrays start at 1, as do its ISO day numbers, with
        // Monday first.
        return jdbc.sql("""
                        SELECT t.id AS trip_id, start.date AS start_date,
                            first_time.minutes AS start_minutes, first_stop.time_zone AS start_time_zone,
                            board.minutes AS board_minutes, alight.minutes AS alight_minutes,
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
                .query((row, n) -> toCandidate(row, from, to))
                .list();
    }

    private static Candidate toCandidate(ResultSet row, Stop from, Stop to) throws SQLException {
        LocalDate startDate = row.getObject("start_date", LocalDate.class);
        TripStart start =
                new TripStart(startDate, row.getInt("start_minutes"), ZoneId.of(row.getString("start_time_zone")));
        OffsetDateTime departure = start.timeAt(row.getInt("board_minutes"), from.timeZone());
        OffsetDateTime arrival = start.timeAt(row.getInt("alight_minutes"), to.timeZone());
        Ride ride = new Ride(
                new OperatorSummary(row.getLong("operator_id"), row.getString("operator_name")),
                TransportMode.valueOf(row.getString("mode")),
                from.summary(),
                to.summary(),
                departure,
                arrival);
        return new Candidate(new Run(row.getLong("trip_id"), startDate), ride);
    }
}
