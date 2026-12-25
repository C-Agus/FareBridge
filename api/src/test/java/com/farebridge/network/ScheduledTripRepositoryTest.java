package com.farebridge.network;

import static com.farebridge.network.TransportMode.BUS;
import static java.time.DayOfWeek.FRIDAY;
import static java.time.DayOfWeek.MONDAY;
import static java.time.DayOfWeek.SUNDAY;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.farebridge.validation.ValidationException;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.Collections;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.dao.DataIntegrityViolationException;

/** NET-04: store scheduled trips. */
class ScheduledTripRepositoryTest extends NetworkTest {

    private static final Set<DayOfWeek> WEEKDAYS = EnumSet.range(MONDAY, FRIDAY);
    private static final Set<DayOfWeek> EVERY_DAY = EnumSet.allOf(DayOfWeek.class);
    private static final LocalDate A_MONDAY = LocalDate.of(2027, 1, 4);
    private static final LocalDate A_FRIDAY = LocalDate.of(2027, 1, 8);
    private static final LocalDate A_SATURDAY = LocalDate.of(2027, 1, 9);

    private long operator;
    private long a;
    private long b;
    private long c;
    private long route;

    @BeforeEach
    void saveARouteWithThreeStops() {
        operator = operators.save(new NewOperator("City Bus", Set.of(BUS), "info@citybus.example")).id();
        a = stop("A");
        b = stop("B");
        c = stop("C");
        route = route(a, b, c);
    }

    @Test
    void returnsTheTripAsSaved() {
        ScheduledTrip saved = trips.save(new NewScheduledTrip(route, Set.of(SUNDAY, MONDAY), List.of(480, 490, 505)));

        assertThat(saved)
                .isEqualTo(new ScheduledTrip(saved.id(), route, Set.of(MONDAY, SUNDAY), List.of(480, 490, 505)));
        assertThat(trips.findById(saved.id())).contains(saved);
    }

    /** NET-04, criterion 1: a time that goes back, at the second stop and at the last. */
    @Test
    void rejectsTimesThatGoBack() {
        assertRejected(
                new NewScheduledTrip(route, WEEKDAYS, List.of(480, 470, 505)),
                "The time at position 2 (minute 470) must be later than the one at position 1 (minute 480)");
        assertRejected(
                new NewScheduledTrip(route, WEEKDAYS, List.of(480, 490, 485)),
                "The time at position 3 (minute 485) must be later than the one at position 2 (minute 490)");
    }

    /** NET-04, criterion 1: "strictly" rules out equal times. */
    @Test
    void rejectsEqualConsecutiveTimes() {
        assertRejected(
                new NewScheduledTrip(route, WEEKDAYS, List.of(480, 490, 490)),
                "The time at position 3 (minute 490) must be later than the one at position 2 (minute 490)");
    }

    /** NET-04, criterion 2. */
    @Test
    void aWeekdayTripIsNotReturnedForASaturday() {
        ScheduledTrip trip = trips.save(new NewScheduledTrip(route, WEEKDAYS, List.of(480, 490, 505)));

        assertThat(trips.findByRouteAndDate(route, A_SATURDAY)).isEmpty();
        assertThat(trips.findByRouteAndDate(route, A_SATURDAY.plusDays(1))).isEmpty();
        assertThat(trips.findByRouteAndDate(route, A_MONDAY)).containsExactly(trip);
        assertThat(trips.findByRouteAndDate(route, A_FRIDAY)).containsExactly(trip);
    }

    /** NET-04, criterion 2: every day is stored in, and looked up from, its own column. */
    @ParameterizedTest
    @EnumSource
    void aTripThatRunsOneDayIsReturnedOnlyForThatDay(DayOfWeek day) {
        trips.save(new NewScheduledTrip(route, Set.of(day), List.of(480, 490, 505)));

        assertThat(A_MONDAY.datesUntil(A_MONDAY.plusWeeks(1))
                        .filter(date -> !trips.findByRouteAndDate(route, date).isEmpty())
                        .map(LocalDate::getDayOfWeek))
                .containsExactly(day);
    }

    /** NET-04: only the route asked for, in order of departure rather than of saving. */
    @Test
    void returnsARoutesTripsEarliestFirst() {
        long otherRoute = route(c, b, a);
        long late = trips.save(new NewScheduledTrip(route, EVERY_DAY, List.of(1000, 1010, 1020))).id();
        long early = trips.save(new NewScheduledTrip(route, EVERY_DAY, List.of(480, 490, 505))).id();
        long other = trips.save(new NewScheduledTrip(otherRoute, EVERY_DAY, List.of(700, 710, 720))).id();

        assertThat(trips.findByRouteAndDate(route, A_MONDAY))
                .extracting(ScheduledTrip::id)
                .containsExactly(early, late);
        assertThat(trips.findByRouteAndDate(otherRoute, A_MONDAY))
                .extracting(ScheduledTrip::id)
                .containsExactly(other);
    }

    /** NET-04, criterion 3: leaves at 23:50 on Friday, arrives at 00:10 on Saturday, and is a Friday trip. */
    @Test
    void aTripPastMidnightBelongsToTheDayItStarts() {
        ScheduledTrip trip = trips.save(new NewScheduledTrip(route, Set.of(FRIDAY), List.of(1430, 1440, 1450)));

        assertThat(trip.stopMinutes()).containsExactly(1430, 1440, 1450);
        assertThat(trips.findByRouteAndDate(route, A_FRIDAY)).containsExactly(trip);
        assertThat(trips.findByRouteAndDate(route, A_SATURDAY)).isEmpty();
    }

    /** NET-04: the first and last minute of a day. */
    @ParameterizedTest
    @ValueSource(ints = {0, 1439})
    void acceptsStartsUpToTheLimits(int start) {
        ScheduledTrip trip = trips.save(new NewScheduledTrip(route, WEEKDAYS, List.of(start, start + 1, start + 2)));

        assertThat(trip.stopMinutes()).containsExactly(start, start + 1, start + 2);
    }

    /** NET-04: a trip that starts at minute 1440 would really start the next day. */
    @ParameterizedTest
    @ValueSource(ints = {-1, 1440})
    void rejectsAStartOutsideItsDay(int start) {
        assertRejected(
                new NewScheduledTrip(route, WEEKDAYS, List.of(start, 1450, 1460)),
                "A trip must start between minute 0 and minute 1439 of its day, but starts at " + start);
    }

    /** NET-04: a loop has two different times at the same stop, one for each position. */
    @Test
    void acceptsATripOnALoop() {
        long loop = route(a, b, c, a);

        ScheduledTrip trip = trips.save(new NewScheduledTrip(loop, WEEKDAYS, List.of(480, 490, 500, 510)));

        assertThat(trip.stopMinutes()).containsExactly(480, 490, 500, 510);
        assertThat(jdbc.sql("""
                                SELECT st.minutes FROM stop_times st JOIN route_stops rs USING (route_id, position)
                                WHERE st.trip_id = ? AND rs.stop_id = ? ORDER BY st.position""")
                        .params(trip.id(), a)
                        .query(Integer.class)
                        .list())
                .containsExactly(480, 510);
    }

    /** NET-04: a time for every position, no fewer and no more. */
    @Test
    void rejectsAMissingOrExtraTime() {
        String problem = "Route " + route + " has 3 stops, so a trip needs that many times, but has ";
        assertRejected(new NewScheduledTrip(route, WEEKDAYS, List.of(480, 490)), problem + 2);
        assertRejected(new NewScheduledTrip(route, WEEKDAYS, List.of(480, 490, 505, 510)), problem + 4);
        assertRejected(new NewScheduledTrip(route, WEEKDAYS, null), problem + 0);
        assertRejected(
                new NewScheduledTrip(route, WEEKDAYS, Arrays.asList(480, null, 505)),
                "The time at position 2 is missing");
    }

    /** NET-04. */
    @Test
    void rejectsATripWithoutRunningDays() {
        String problem = "A trip needs at least one running day";
        assertRejected(new NewScheduledTrip(route, Set.of(), List.of(480, 490, 505)), problem);
        assertRejected(new NewScheduledTrip(route, null, List.of(480, 490, 505)), problem);
        assertRejected(
                new NewScheduledTrip(route, Collections.singleton(null), List.of(480, 490, 505)),
                "A trip's running days can't include an empty one");
    }

    /** NET-04. */
    @Test
    void rejectsAnUnknownRoute() {
        assertRejected(new NewScheduledTrip(-1, WEEKDAYS, List.of(480, 490, 505)), "Route -1 doesn't exist");
    }

    /** NET-04: every problem is reported at once. */
    @Test
    void reportsEveryProblem() {
        assertRejected(
                new NewScheduledTrip(-1, Set.of(), List.of(-5, -5)),
                "A trip needs at least one running day",
                "Route -1 doesn't exist",
                "A trip must start between minute 0 and minute 1439 of its day, but starts at -5",
                "The time at position 2 (minute -5) must be later than the one at position 1 (minute -5)");
    }

    /** NET-04: the database fails on the third time, after the trip and two times were written. */
    @Test
    void leavesNothingBehindWhenTheDatabaseFailsPartway() {
        jdbc.sql("ALTER TABLE stop_times ADD CONSTRAINT forced_failure CHECK (position < 3)").update();
        try {
            assertThatThrownBy(() -> trips.save(new NewScheduledTrip(route, WEEKDAYS, List.of(480, 490, 505))))
                    .isInstanceOf(DataIntegrityViolationException.class)
                    .hasMessageContaining("forced_failure");
        } finally {
            jdbc.sql("ALTER TABLE stop_times DROP CONSTRAINT forced_failure").update();
        }
        assertNothingSaved();
    }

    /** NET-04. */
    @Test
    void findsNothingForUnknownIds() {
        assertThat(trips.findById(999)).isEmpty();
        assertThat(trips.findByRouteAndDate(999, A_MONDAY)).isEmpty();
    }

    private long route(Long... stopIds) {
        return routes.save(new NewRoute(operator, BUS, List.of(stopIds))).id();
    }

    private void assertRejected(NewScheduledTrip trip, String... problems) {
        assertThatExceptionOfType(ValidationException.class)
                .isThrownBy(() -> trips.save(trip))
                .satisfies(e -> assertThat(e.problems()).containsExactly(problems));
        assertNothingSaved();
    }

    private void assertNothingSaved() {
        assertThat(rowsIn("scheduled_trips")).isZero();
        assertThat(rowsIn("stop_times")).isZero();
    }
}
