package com.farebridge.network;

import static com.farebridge.network.TransportMode.BUS;
import static com.farebridge.network.TransportMode.SHUTTLE;
import static com.farebridge.network.TransportMode.VAN;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.farebridge.validation.ValidationException;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;

/** NET-03: store operator routes. */
class RouteRepositoryTest extends NetworkTest {

    private long operator;
    private long a;
    private long b;
    private long c;

    @BeforeEach
    void saveAnOperatorAndStops() {
        operator = operators.save(new NewOperator("City Bus", Set.of(BUS, SHUTTLE), "info@citybus.example")).id();
        a = stop("A");
        b = stop("B");
        c = stop("C");
    }

    /** NET-03, criterion 1. */
    @Test
    void rejectsARouteWithFewerThanTwoStops() {
        assertRejected(new NewRoute(operator, BUS, null), "A route needs at least two stops, but has 0");
        assertRejected(new NewRoute(operator, BUS, List.of()), "A route needs at least two stops, but has 0");
        assertRejected(new NewRoute(operator, BUS, List.of(a)), "A route needs at least two stops, but has 1");
    }

    /** NET-03, criterion 2. The stops are not in id order, so the order can't come from the ids. */
    @Test
    void returnsStopsInTravelOrder() {
        Route saved = routes.save(new NewRoute(operator, SHUTTLE, List.of(c, a, b)));

        assertThat(saved.operatorId()).isEqualTo(operator);
        assertThat(saved.mode()).isEqualTo(SHUTTLE);
        assertThat(saved.stops()).extracting(Stop::name).containsExactly("C", "A", "B");
        assertThat(routes.findById(saved.id())).contains(saved);
    }

    /** NET-03, criterion 3. */
    @Test
    void rejectsAModeTheOperatorDoesNotRun() {
        assertRejected(
                new NewRoute(operator, VAN, List.of(a, b)), "City Bus doesn't run VAN. Its modes: [BUS, SHUTTLE]");
        assertRejected(new NewRoute(operator, null, List.of(a, b)), "A route needs a transport mode");
    }

    /** NET-03, criterion 4: twice in a row is rejected. */
    @Test
    void rejectsTheSameStopTwiceInARow() {
        assertRejected(
                new NewRoute(operator, BUS, List.of(a, b, b, c)),
                "Stop " + b + " is at positions 2 and 3. A route can't visit the same stop twice in a row");
    }

    /** NET-03, criteria 2 and 4: a later return is accepted, and each visit keeps its place. */
    @Test
    void acceptsALoop() {
        long loop = routes.save(new NewRoute(operator, BUS, List.of(a, b, c, a))).id();
        long thereAndBack = routes.save(new NewRoute(operator, BUS, List.of(a, b, a))).id();

        assertThat(routes.findById(loop).orElseThrow().stops()).extracting(Stop::id).containsExactly(a, b, c, a);
        assertThat(routes.findById(thereAndBack).orElseThrow().stops())
                .extracting(Stop::id)
                .containsExactly(a, b, a);
        assertThat(jdbc.sql("SELECT position FROM route_stops WHERE route_id = ? ORDER BY position")
                        .param(loop)
                        .query(Integer.class)
                        .list())
                .containsExactly(1, 2, 3, 4);
    }

    /** NET-03: each unknown stop is reported once, even on a loop. */
    @Test
    void rejectsUnknownOperatorsAndStops() {
        assertRejected(
                new NewRoute(-1, BUS, List.of(-2L, a, -2L)), "Operator -1 doesn't exist", "Stop -2 doesn't exist");
        assertRejected(
                new NewRoute(operator, BUS, Arrays.asList(a, null)), "A route's stops can't include an empty one");
    }

    /** NET-03: the database fails on the third stop, after the route and two stops were written. */
    @Test
    void leavesNothingBehindWhenTheDatabaseFailsPartway() {
        jdbc.sql("ALTER TABLE route_stops ADD CONSTRAINT forced_failure CHECK (position < 3)").update();
        try {
            assertThatThrownBy(() -> routes.save(new NewRoute(operator, BUS, List.of(a, b, c))))
                    .isInstanceOf(DataIntegrityViolationException.class)
                    .hasMessageContaining("forced_failure");
        } finally {
            jdbc.sql("ALTER TABLE route_stops DROP CONSTRAINT forced_failure").update();
        }
        assertNothingSaved();
    }

    /** NET-03. */
    @Test
    void findsNothingForAnUnknownId() {
        assertThat(routes.findById(999)).isEmpty();
    }

    private void assertRejected(NewRoute route, String... problems) {
        assertThatExceptionOfType(ValidationException.class)
                .isThrownBy(() -> routes.save(route))
                .satisfies(e -> assertThat(e.problems()).containsExactly(problems));
        assertNothingSaved();
    }

    private void assertNothingSaved() {
        assertThat(rowsIn("routes")).isZero();
        assertThat(rowsIn("route_stops")).isZero();
    }
}
