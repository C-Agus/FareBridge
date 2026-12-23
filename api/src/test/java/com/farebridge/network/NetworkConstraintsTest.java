package com.farebridge.network;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.dao.DataIntegrityViolationException;

/**
 * NET-01, NET-02, NET-03: the database rejects bad rows by itself. These tests use SQL directly, without
 * the Java checks, and name the constraint or required column that must do the rejecting. The rules that
 * only Java enforces are listed in D13 (docs/decisions.md).
 */
class NetworkConstraintsTest extends NetworkTest {

    /** Operator 1 runs BUS and SHUTTLE, operator 2 runs VAN. Route 1 is a BUS route with no stops yet. */
    @BeforeEach
    void insertRows() {
        run("INSERT INTO operators (name, contact_email) VALUES ('City Bus', 'a@b'), ('Van Go', 'c@d')");
        run("INSERT INTO operator_modes VALUES (1, 'BUS'), (1, 'SHUTTLE'), (2, 'VAN')");
        run("INSERT INTO stops (name, latitude, longitude) VALUES ('A', 90, 180), ('B', -90, -180)");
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
                "INSERT INTO stops (name, latitude, longitude) VALUES (%s, %s, %s)"
                        .formatted(name, latitude, longitude),
                rejectedBy);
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
