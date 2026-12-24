package com.farebridge.planning;

import com.farebridge.network.Stop;
import com.farebridge.network.StopSummary;
import com.farebridge.network.TransportMode;
import java.time.LocalDateTime;
import java.util.List;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** Finds the trips that go from one stop to another (PLN-03). */
@Repository
class RideRepository {

    private final JdbcClient jdbc;

    RideRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /**
     * Rides of active operators that leave {@code from} between the two times, both included, and reach
     * {@code to} later on the same trip. The times must be less than a day apart.
     *
     * <p>A loop can pass a stop more than once. Each trip is still listed once, with the earliest arrival,
     * and the latest departure that makes it.
     */
    List<Ride> findDirect(Stop from, Stop to, LocalDateTime earliest, LocalDateTime latest) {
        // Stop times count from midnight of the day the trip starts (D14). So this takes the dates on which
        // the rider could board, and goes back from each to the day on which the trip started: minute 1450 is
        // 00:10 on the day after. PostgreSQL divides whole numbers without a remainder, and its arrays start
        // at 1, as do its ISO day numbers, with Monday first.
        return jdbc.sql("""
                        SELECT DISTINCT ON (t.id, start.date)
                            o.id AS operator_id, o.name AS operator_name, r.mode,
                            start.date + board.minutes * INTERVAL '1 minute' AS departure,
                            start.date + alight.minutes * INTERVAL '1 minute' AS arrival
                        FROM route_stops origin
                            JOIN route_stops destination
                                ON destination.route_id = origin.route_id AND destination.position > origin.position
                            JOIN routes r ON r.id = origin.route_id
                            JOIN operators o ON o.id = r.operator_id
                            JOIN scheduled_trips t ON t.route_id = r.id
                            JOIN stop_times board ON board.trip_id = t.id AND board.position = origin.position
                            JOIN stop_times alight ON alight.trip_id = t.id AND alight.position = destination.position
                            CROSS JOIN (VALUES (CAST(:firstDate AS date)), (CAST(:lastDate AS date))) AS boarding (date)
                            CROSS JOIN LATERAL (SELECT boarding.date - board.minutes / 1440) AS start (date)
                        WHERE origin.stop_id = :from
                          AND destination.stop_id = :to
                          AND o.status = 'ACTIVE'
                          AND (ARRAY[t.runs_monday, t.runs_tuesday, t.runs_wednesday, t.runs_thursday,
                                     t.runs_friday, t.runs_saturday, t.runs_sunday])[EXTRACT(ISODOW FROM start.date)]
                          AND start.date + board.minutes * INTERVAL '1 minute' BETWEEN :earliest AND :latest
                        ORDER BY t.id, start.date, alight.minutes, board.minutes DESC""")
                .param("firstDate", earliest.toLocalDate())
                .param("lastDate", latest.toLocalDate())
                .param("from", from.id())
                .param("to", to.id())
                .param("earliest", earliest)
                .param("latest", latest)
                .query((row, n) -> new Ride(
                        new OperatorSummary(row.getLong("operator_id"), row.getString("operator_name")),
                        TransportMode.valueOf(row.getString("mode")),
                        from.summary(),
                        to.summary(),
                        row.getObject("departure", LocalDateTime.class),
                        row.getObject("arrival", LocalDateTime.class)))
                .list();
    }
}
