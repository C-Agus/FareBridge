package com.farebridge.network;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.dao.DataIntegrityViolationException;

/**
 * NET-01 to NET-05: the database rejects bad rows by itself. These tests use SQL directly, without the Java
 * checks, and name the constraint or required column that must do the rejecting. The rules that only Java
 * enforces are listed in D13 and D14 (docs/decisions.md).
 */
class NetworkConstraintsTest extends NetworkTest {

    /** Operator 1 runs BUS and SHUTTLE, operator 2 runs VAN. Route 1 is a BUS route with no stops yet. */
    @BeforeEach
    void insertRows() {
        run("INSERT INTO operators (name, contact_email) VALUES ('City Bus', 'a@b'), ('Van Go', 'c@d')");
        run("INSERT INTO operator_modes VALUES (1, 'BUS'), (1, 'SHUTTLE'), (2, 'VAN')");
        run("INSERT INTO stops (name, latitude, longitude, time_zone) VALUES ('A', 90, 180, 'America/New_York'),"
                + " ('B', -90, -180, 'America/Chicago')");
        run("INSERT INTO routes (operator_id, mode) VALUES (1, 'BUS')");
    }

    /** NET-01, criterion 2. */
    @Test
    void operatorStatusDefaultsToActive() {
        assertThat(jdbc.sql("SELECT status FROM operators WHERE id = 1").query(String.class).single())
                .isEqualTo("ACTIVE");
    }

    /** NET-01, criterion 1 (name), and the other operator rules. */
    @ParameterizedTest
    @CsvSource(quoteCharacter = '"', value = {
        "NULL,     'a@b', 'ACTIVE', column \"name\"",
        "'',       'a@b', 'ACTIVE', operators_name_not_blank",
        "E' \\t',  'a@b', 'ACTIVE', operators_name_not_blank",
        "'City',   NULL,  'ACTIVE', column \"contact_email\"",
        "'City',   'a.b', 'ACTIVE', operators_contact_email_shape",
        "'City',   E'a@b\\n', 'ACTIVE', operators_contact_email_shape",
        "'City',   'a@b', NULL,     column \"status\"",
        "'City',   'a@b', 'CLOSED', operators_status_known"
    })
    void rejectsBadOperators(String name, String email, String status, String rejectedBy) {
        assertRejected(
                "INSERT INTO operators (name, contact_email, status) VALUES (%s, %s, %s)"
                        .formatted(name, email, status),
                rejectedBy);
    }

    /** NET-01: only known modes, once each, for an operator that exists. */
    @ParameterizedTest
    @CsvSource(quoteCharacter = '"', value = {
        "1,  NULL,   column \"mode\"",
        "1,  'TRAM', operator_modes_mode_known",
        "1,  'BUS',  operator_modes_pkey",
        "99, 'BUS',  operator_modes_operator_fkey"
    })
    void rejectsBadOperatorModes(String operatorId, String mode, String rejectedBy) {
        assertRejected("INSERT INTO operator_modes VALUES (%s, %s)".formatted(operatorId, mode), rejectedBy);
    }

    /** NET-02, criterion 2. The stops inserted before each test sit exactly on the limits. */
    @ParameterizedTest
    @CsvSource(quoteCharacter = '"', value = {
        "'X',  90.0000001,  0,            stops_latitude_range",
        "'X',  -90.0000001, 0,            stops_latitude_range",
        "'X',  'NaN',       0,            stops_latitude_range",
        "'X',  0,           180.0000001,  stops_longitude_range",
        "'X',  0,           -180.0000001, stops_longitude_range",
        "'X',  0,           'NaN',        stops_longitude_range",
        "'X',  NULL,        0,            column \"latitude\"",
        "'X',  0,           NULL,         column \"longitude\"",
        "NULL, 0,           0,            column \"name\"",
        "' ',  0,           0,            stops_name_not_blank"
    })
    void rejectsBadStops(String name, String latitude, String longitude, String rejectedBy) {
        assertRejected(
                "INSERT INTO stops (name, latitude, longitude, time_zone) VALUES (%s, %s, %s, 'America/New_York')"
                        .formatted(name, latitude, longitude),
                rejectedBy);
    }

    /** NET-02, criteria 5 and 6. Stop A has no description, and stop A by the river has one. */
    @ParameterizedTest
    @CsvSource(quoteCharacter = '"', value = {
        "'A', NULL,           stops_name_and_description_key",
        "'A', 'By the river', stops_name_and_description_key",
        "\"repeat('x', 201)\", NULL, stops_name_length",
        "'A', \"repeat('x', 201)\", stops_description_length",
        "'A', '',             stops_description_trimmed",
        "'A', E' \\t',        stops_description_trimmed",
        "'A', 'By the river ', stops_description_trimmed"
    })
    void rejectsBadStopDescriptions(String name, String description, String rejectedBy) {
        String insert = "INSERT INTO stops (name, description, latitude, longitude, time_zone)"
                + " VALUES (%s, %s, 0, 0, 'America/New_York')";
        run(insert.formatted("'A'", "'By the river'"));

        assertRejected(insert.formatted(name, description), rejectedBy);
    }

    /** NET-02, criterion 7. A place that PostgreSQL doesn't know fails with its own error, not a constraint. */
    @ParameterizedTest
    @CsvSource(quoteCharacter = '"', value = {
        "NULL,                 column \"time_zone\"",
        "'',                   stops_time_zone_is_a_place",
        "'UTC-5',              stops_time_zone_is_a_place",
        "'EST',                stops_time_zone_is_a_place",
        "'Etc/GMT+5',          stops_time_zone_is_a_place",
        "'America/Foo5',       stops_time_zone_is_a_place",
        "'America/Willowbend', time zone \"America/Willowbend\" not recognized"
    })
    void rejectsBadTimeZones(String timeZone, String rejectedBy) {
        String insert = "INSERT INTO stops (name, latitude, longitude, time_zone) VALUES ('X', 0, 0, " + timeZone + ")";

        assertThatThrownBy(() -> run(insert)).rootCause().hasMessageContaining(rejectedBy);
    }

    /** NET-02, criterion 7: V8 had a default for the stops that already existed. A new stop has none. */
    @Test
    void aNewStopHasNoDefaultTimeZone() {
        assertRejected("INSERT INTO stops (name, latitude, longitude) VALUES ('X', 0, 0)", "column \"time_zone\"");
    }

    /** NET-03, criterion 3: VAN is a real mode, but another operator's. */
    @ParameterizedTest
    @CsvSource(quoteCharacter = '"', value = {
        "1,    'VAN', routes_operator_mode_fkey",
        "99,   'BUS', routes_operator_mode_fkey",
        "NULL, 'BUS', column \"operator_id\"",
        "1,    NULL,  column \"mode\""
    })
    void rejectsBadRoutes(String operatorId, String mode, String rejectedBy) {
        assertRejected(
                "INSERT INTO routes (operator_id, mode) VALUES (%s, %s)".formatted(operatorId, mode), rejectedBy);
    }

    /** NET-03, criterion 3: it stays true afterwards, because a mode in use can't be removed. */
    @Test
    void anOperatorKeepsTheModesItsRoutesUse() {
        assertRejected(
                "DELETE FROM operator_modes WHERE operator_id = 1 AND mode = 'BUS'", "routes_operator_mode_fkey");

        run("DELETE FROM operator_modes WHERE operator_id = 1 AND mode = 'SHUTTLE'");
    }

    /** NET-03: every place on a route has a position, and the position identifies it. */
    @ParameterizedTest
    @CsvSource(quoteCharacter = '"', value = {
        "1,    0,    1,    route_stops_position_from_one",
        "1,    NULL, 1,    column \"position\"",
        "NULL, 1,    1,    column \"route_id\"",
        "1,    1,    NULL, column \"stop_id\"",
        "99,   1,    1,    route_stops_route_fkey",
        "1,    1,    99,   route_stops_stop_fkey"
    })
    void rejectsBadRouteStops(String routeId, String position, String stopId, String rejectedBy) {
        assertRejected("INSERT INTO route_stops VALUES (%s, %s, %s)".formatted(routeId, position, stopId), rejectedBy);
    }

    /** NET-03. */
    @Test
    void rejectsTwoStopsAtOnePosition() {
        run("INSERT INTO route_stops VALUES (1, 1, 1)");

        assertRejected("INSERT INTO route_stops VALUES (1, 1, 2)", "route_stops_pkey");
    }

    /** NET-03, criterion 4: next to an existing visit, on either side, whatever order rows arrive in. */
    @ParameterizedTest
    @ValueSource(ints = {2, 4})
    void rejectsTheSameStopTwiceInARow(int neighbour) {
        run("INSERT INTO route_stops VALUES (1, 3, 1)");

        assertRejected("INSERT INTO route_stops VALUES (1, " + neighbour + ", 1)", "route_stops_no_immediate_repeat");
    }

    /** NET-03, criterion 4: a loop, and the same stop on another route, are both fine. */
    @Test
    void acceptsALoopAndAStopSharedByRoutes() {
        run("INSERT INTO routes (operator_id, mode) VALUES (2, 'VAN')");
        run("INSERT INTO route_stops VALUES (1, 1, 1), (1, 2, 2), (1, 3, 1), (2, 1, 2), (2, 2, 1)");

        assertThat(rowsIn("route_stops")).isEqualTo(5);
    }

    /** NET-04: at least one running day, on a route that exists. The days are Monday first. */
    @ParameterizedTest
    @CsvSource(quoteCharacter = '"', value = {
        "1,    \"false, false, false, false, false, false, false\",    scheduled_trips_some_running_day",
        "99,   \"true, true, true, true, true, true, true\",    scheduled_trips_route_fkey",
        "NULL, \"true, true, true, true, true, true, true\",    column \"route_id\""
    })
    void rejectsBadScheduledTrips(String routeId, String days, String rejectedBy) {
        assertRejected(insertTrip(routeId, days), rejectedBy);
    }

    /** NET-04: every day must say yes or no. */
    @ParameterizedTest
    @ValueSource(strings = {"monday", "tuesday", "wednesday", "thursday", "friday", "saturday", "sunday"})
    void rejectsAnUnsetRunningDay(String day) {
        run(insertTrip("1", "true, true, true, true, true, true, true"));

        assertRejected("UPDATE scheduled_trips SET runs_" + day + " = NULL", "column \"runs_" + day + "\"");
    }

    /** NET-04: any single day is enough. */
    @ParameterizedTest
    @ValueSource(ints = {0, 1, 2, 3, 4, 5, 6})
    void acceptsATripThatRunsOneDayAWeek(int day) {
        List<String> days = new ArrayList<>(Collections.nCopies(7, "false"));
        days.set(day, "true");

        run(insertTrip("1", String.join(", ", days)));

        assertThat(rowsIn("scheduled_trips")).isEqualTo(1);
    }

    /**
     * NET-04, criterion 1, and the other stop time rules. Trip 1 runs on route 1, which has 4 positions, and
     * already has a time at position 1 (minute 600) and position 2 (minute 610). Route 2 has 5 positions.
     */
    @ParameterizedTest
    @CsvSource(quoteCharacter = '"', value = {
        // trip, route, position, minutes, previous minutes
        "1,    1,    3,    610,  610,  stop_times_strictly_increasing",
        "1,    1,    3,    609,  610,  stop_times_strictly_increasing",
        "1,    1,    3,    605,  604,  stop_times_previous_fkey", // a false copy of the previous time
        "1,    1,    4,    620,  610,  stop_times_previous_fkey", // skips position 3
        "1,    1,    3,    620,  NULL, stop_times_previous_unless_first",
        "2,    1,    1,    600,  590,  stop_times_previous_unless_first",
        "2,    1,    1,    -1,   NULL, stop_times_starts_on_its_day",
        "2,    1,    1,    1440, NULL, stop_times_starts_on_its_day",
        "1,    1,    2,    620,  600,  stop_times_pkey",
        "1,    2,    3,    620,  610,  stop_times_trip_fkey", // another route's position
        "99,   1,    1,    600,  NULL, stop_times_trip_fkey",
        "3,    1,    5,    640,  630,  stop_times_route_position_fkey", // past the end of the route
        "NULL, 1,    1,    600,  NULL, column \"trip_id\"",
        "1,    NULL, 3,    620,  610,  column \"route_id\"",
        "1,    1,    NULL, 620,  610,  column \"position\"",
        "1,    1,    3,    NULL, 610,  column \"minutes\""
    })
    void rejectsBadStopTimes(
            String trip, String route, String position, String minutes, String previous, String rejectedBy) {
        insertTripsWithTimes();

        assertRejected(insertTime(trip, route, position, minutes, previous), rejectedBy);
    }

    /** NET-04, criterion 1: it stays true afterwards, because the next position refers to this time. */
    @Test
    void aStopTimeCannotChangeUnderTheNextOne() {
        insertTripsWithTimes();

        assertRejected(
                "UPDATE stop_times SET minutes = 615 WHERE trip_id = 1 AND position = 1", "stop_times_previous_fkey");
        assertRejected("DELETE FROM stop_times WHERE trip_id = 1 AND position = 1", "stop_times_previous_fkey");
    }

    /** NET-04: the first and last minute of the day, and a trip that runs past midnight. */
    @Test
    void acceptsStartsUpToTheLimitsAndTimesPastMidnight() {
        insertTripsWithTimes();

        run(insertTime("2", "1", "1", "0", "NULL"));
        run(insertTrip("1", "true, true, true, true, true, true, true"));
        run(insertTime("4", "1", "1", "1439", "NULL"));
        run(insertTime("4", "1", "2", "1440", "1439"));

        assertThat(rowsIn("stop_times WHERE trip_id IN (2, 4)")).isEqualTo(3);
    }

    /** NET-05, criterion 2 (a negative fare), and the other fare rules. Operator 1 has a fare from 1 Sep. */
    @ParameterizedTest
    @CsvSource(quoteCharacter = '"', value = {
        "1,    '2026-11-01', -1,   'USD', operator_fares_amount_not_negative",
        "1,    '2026-11-01', 150,  'EUR', operator_fares_currency_supported",
        "1,    '2026-11-01', 150,  'usd', operator_fares_currency_supported",
        "1,    '2026-09-01', 175,  'USD', operator_fares_pkey",
        "99,   '2026-11-01', 150,  'USD', operator_fares_operator_fkey",
        "NULL, '2026-11-01', 150,  'USD', column \"operator_id\"",
        "1,    NULL,         150,  'USD', column \"effective_from\"",
        "1,    '2026-11-01', NULL, 'USD', column \"amount_cents\"",
        "1,    '2026-11-01', 150,  NULL,  column \"currency\""
    })
    void rejectsBadFares(String operatorId, String date, String cents, String currency, String rejectedBy) {
        run("INSERT INTO operator_fares VALUES (1, '2026-09-01', 150, 'USD')");

        assertRejected(
                "INSERT INTO operator_fares VALUES (%s, %s, %s, %s)".formatted(operatorId, date, cents, currency),
                rejectedBy);
    }

    /** NET-05: a zero fare, and another operator's fare from the same date. */
    @Test
    void acceptsAZeroFareAndTheSameDateForAnotherOperator() {
        run("INSERT INTO operator_fares VALUES (1, '2026-09-01', 0, 'USD'), (2, '2026-09-01', 150, 'USD')");

        assertThat(rowsIn("operator_fares")).isEqualTo(2);
    }

    /** Trips 1 to 3 run on route 1. Trip 3 has a time at all 4 positions, trip 2 has none. */
    private void insertTripsWithTimes() {
        run("INSERT INTO routes (operator_id, mode) VALUES (2, 'VAN')");
        run("INSERT INTO route_stops VALUES (1, 1, 1), (1, 2, 2), (1, 3, 1), (1, 4, 2)");
        run("INSERT INTO route_stops VALUES (2, 1, 1), (2, 2, 2), (2, 3, 1), (2, 4, 2), (2, 5, 1)");
        for (int trip = 1; trip <= 3; trip++) {
            run(insertTrip("1", "true, true, true, true, true, false, false"));
        }
        run(insertTime("1", "1", "1", "600", "NULL"));
        run(insertTime("1", "1", "2", "610", "600"));
        run(insertTime("3", "1", "1", "600", "NULL"));
        run(insertTime("3", "1", "2", "610", "600"));
        run(insertTime("3", "1", "3", "620", "610"));
        run(insertTime("3", "1", "4", "630", "620"));
    }

    private static String insertTrip(String routeId, String days) {
        return """
                INSERT INTO scheduled_trips (route_id, runs_monday, runs_tuesday, runs_wednesday, runs_thursday,
                    runs_friday, runs_saturday, runs_sunday)
                VALUES (%s, %s)""".formatted(routeId, days);
    }

    private static String insertTime(String trip, String route, String position, String minutes, String previous) {
        return """
                INSERT INTO stop_times (trip_id, route_id, position, minutes, previous_minutes)
                VALUES (%s, %s, %s, %s, %s)""".formatted(trip, route, position, minutes, previous);
    }

    private void run(String sql) {
        jdbc.sql(sql).update();
    }

    private void assertRejected(String sql, String rejectedBy) {
        assertThatThrownBy(() -> run(sql))
                .isInstanceOf(DataIntegrityViolationException.class)
                .rootCause()
                .hasMessageContaining(rejectedBy);
    }
}
