package com.farebridge.network;

import com.farebridge.validation.ValidationException;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

/** Stores scheduled trips and their stop times (NET-04). */
@Repository
public class ScheduledTripRepository {

    private static final int MINUTES_IN_A_DAY = 24 * 60;

    private static final String SELECT = """
            SELECT t.*, ARRAY(SELECT st.minutes FROM stop_times st WHERE st.trip_id = t.id ORDER BY st.position)
                AS stop_minutes
            FROM scheduled_trips t
            """;

    private final JdbcClient jdbc;
    private final RouteRepository routes;

    ScheduledTripRepository(JdbcClient jdbc, RouteRepository routes) {
        this.jdbc = jdbc;
        this.routes = routes;
    }

    /** Saves the trip and all its stop times together, or nothing. */
    @Transactional
    public ScheduledTrip save(NewScheduledTrip trip) {
        validate(trip);
        long id = insertTrip(trip);
        int position = 1;
        Integer previousMinutes = null;
        for (Integer minutes : trip.stopMinutes()) {
            jdbc.sql("""
                            INSERT INTO stop_times (trip_id, route_id, position, minutes, previous_minutes)
                            VALUES (:id, :routeId, :position, :minutes, :previousMinutes)""")
                    .param("id", id)
                    .param("routeId", trip.routeId())
                    .param("position", position++)
                    .param("minutes", minutes)
                    .param("previousMinutes", previousMinutes)
                    .update();
            previousMinutes = minutes;
        }
        return findById(id).orElseThrow();
    }

    public Optional<ScheduledTrip> findById(long id) {
        return jdbc.sql(SELECT + "WHERE t.id = :id")
                .param("id", id)
                .query(ScheduledTripRepository::toTrip)
                .optional();
    }

    /**
     * The route's trips that start on the date, in the time zone of its first stop, earliest first. A trip that started the day before and is
     * still running after midnight belongs to the day before, so it isn't included.
     */
    public List<ScheduledTrip> findByRouteAndDate(long routeId, LocalDate date) {
        // PostgreSQL arrays start at 1, and so do Java's day numbers, with Monday first.
        return jdbc.sql(SELECT + """
                        WHERE t.route_id = :routeId
                          AND (ARRAY[runs_monday, runs_tuesday, runs_wednesday, runs_thursday, runs_friday,
                                     runs_saturday, runs_sunday])[:day]
                        ORDER BY stop_minutes, t.id""")
                .param("routeId", routeId)
                .param("day", date.getDayOfWeek().getValue())
                .query(ScheduledTripRepository::toTrip)
                .list();
    }

    private long insertTrip(NewScheduledTrip trip) {
        JdbcClient.StatementSpec insert = jdbc.sql("""
                        INSERT INTO scheduled_trips (route_id, runs_monday, runs_tuesday, runs_wednesday,
                            runs_thursday, runs_friday, runs_saturday, runs_sunday)
                        VALUES (:routeId, :runs_monday, :runs_tuesday, :runs_wednesday,
                            :runs_thursday, :runs_friday, :runs_saturday, :runs_sunday)
                        RETURNING id""")
                .param("routeId", trip.routeId());
        for (DayOfWeek day : DayOfWeek.values()) {
            insert = insert.param(columnFor(day), trip.runningDays().contains(day));
        }
        return insert.query(Long.class).single();
    }

    private static ScheduledTrip toTrip(ResultSet row, int rowNumber) throws SQLException {
        Set<DayOfWeek> runningDays = EnumSet.noneOf(DayOfWeek.class);
        for (DayOfWeek day : DayOfWeek.values()) {
            if (row.getBoolean(columnFor(day))) {
                runningDays.add(day);
            }
        }
        Integer[] stopMinutes = (Integer[]) row.getArray("stop_minutes").getArray();
        return new ScheduledTrip(row.getLong("id"), row.getLong("route_id"), runningDays, List.of(stopMinutes));
    }

    /** Such as runs_monday. */
    private static String columnFor(DayOfWeek day) {
        return "runs_" + day.name().toLowerCase(Locale.ROOT);
    }

    private void validate(NewScheduledTrip trip) {
        List<String> problems = new ArrayList<>();
        if (trip.runningDays() == null || trip.runningDays().isEmpty()) {
            problems.add("A trip needs at least one running day");
        } else if (trip.runningDays().stream().anyMatch(Objects::isNull)) {
            problems.add("A trip's running days can't include an empty one");
        }
        List<Integer> stopMinutes = trip.stopMinutes() == null ? List.of() : trip.stopMinutes();
        checkCoversRoute(trip.routeId(), stopMinutes, problems);
        checkTimes(stopMinutes, problems);
        ValidationException.throwIfAny(problems);
    }

    private void checkCoversRoute(long routeId, List<Integer> stopMinutes, List<String> problems) {
        Optional<Route> route = routes.findById(routeId);
        if (route.isEmpty()) {
            problems.add("Route " + routeId + " doesn't exist");
        } else if (stopMinutes.size() != route.get().stops().size()) {
            problems.add("Route " + routeId + " has " + route.get().stops().size()
                    + " stops, so a trip needs that many times, but has " + stopMinutes.size());
        }
    }

    private static void checkTimes(List<Integer> stopMinutes, List<String> problems) {
        for (int i = 0; i < stopMinutes.size(); i++) {
            Integer minutes = stopMinutes.get(i);
            Integer previous = i == 0 ? null : stopMinutes.get(i - 1);
            if (minutes == null) {
                problems.add("The time at position " + (i + 1) + " is missing");
            } else if (i == 0 && (minutes < 0 || minutes >= MINUTES_IN_A_DAY)) {
                problems.add("A trip must start between minute 0 and minute " + (MINUTES_IN_A_DAY - 1)
                        + " of its day, but starts at " + minutes);
            } else if (previous != null && minutes <= previous) {
                problems.add("The time at position " + (i + 1) + " (minute " + minutes
                        + ") must be later than the one at position " + i + " (minute " + previous + ")");
            }
        }
    }
}
