package com.farebridge.network;

import static com.farebridge.network.TransportMode.BUS;
import static com.farebridge.network.TransportMode.SHUTTLE;
import static com.farebridge.network.TransportMode.VAN;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.assertj.core.api.Assertions.tuple;

import com.farebridge.money.Money;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.test.context.TestPropertySource;

/** NET-06: the demo town. {@link DemoNetworkStartupTest} covers when it loads. */
@TestPropertySource(properties = "farebridge.load-demo-network=true")
class DemoNetworkTest extends NetworkTest {

    /** PLN-04's default. */
    private static final int MINUTES_TO_CHANGE = 3;

    /** Not a rule of the planner. Without it, a bus at 7:05 and a shuttle at 22:26 would count as a connection. */
    private static final int LONGEST_WAIT = 15;

    private static final List<String> TABLES = List.of(
            "operators", "operator_modes", "stops", "routes", "route_stops", "scheduled_trips", "stop_times",
            "operator_fares");

    @Autowired
    DemoNetwork demoNetwork;

    /** NET-06, criterion 1. */
    @Test
    void hasThreeOperatorsAndAtLeastTwoSharedStops() {
        load();

        assertThat(rowsIn("operators")).isEqualTo(3);
        // The other tests find stops by name.
        assertThat(jdbc.sql("SELECT name FROM stops").query(String.class).list()).doesNotHaveDuplicates();
        assertThat(jdbc.sql("""
                        SELECT s.name
                        FROM stops s
                            JOIN route_stops rs ON rs.stop_id = s.id
                            JOIN routes r ON r.id = rs.route_id
                        GROUP BY s.id
                        HAVING count(DISTINCT r.operator_id) > 1""")
                .query(String.class)
                .list())
                .contains("Transfer Stop")
                .hasSizeGreaterThanOrEqualTo(2);
    }

    /**
     * NET-06, criterion 2: the data has the connection that the search will need. PLN-04 tests the same trip
     * through the real search.
     */
    @Test
    void homeToClinicNeedsATransferAndHasOneEveryDay() {
        load();

        assertThat(operatorsServing("Home")).doesNotContainAnyElementsOf(operatorsServing("Clinic"));
        for (DayOfWeek day : DayOfWeek.values()) {
            assertThat(connections("Home", "Clinic", day)).as("%s", day).isNotEmpty();
            assertThat(connections("Clinic", "Home", day)).as("%s", day).isNotEmpty();
        }
    }

    /** NET-06: the example in the wireframes and CLAUDE.md. The two fares add up to $3.50. */
    @Test
    void hasTheWorkedExampleEveryDay() {
        load();
        Leg bus = new Leg("Willowbend Bus", BUS, "Home", at(9, 5), "Transfer Stop", at(9, 20), Money.usd(200));
        Leg shuttle =
                new Leg("Pebble Shuttle", SHUTTLE, "Transfer Stop", at(9, 26), "Clinic", at(9, 39), Money.usd(150));

        for (DayOfWeek day : DayOfWeek.values()) {
            assertThat(connections("Home", "Clinic", day)).as("%s", day).contains(new Connection(bus, shuttle));
        }
    }

    /** NET-06: a trip with a short transfer leaves at least once an hour, in both directions. */
    @Test
    void homeToClinicRunsFromEarlyMorningToLateEvening() {
        load();

        for (DayOfWeek day : DayOfWeek.values()) {
            assertLeavesHourly("Home", "Clinic", day, at(7, 5), at(21, 5));
            assertLeavesHourly("Clinic", "Home", day, at(7, 45), at(21, 45));
        }
    }

    /** NET-06: the fares in the README, already in force when the demo town was added. */
    @Test
    void everyOperatorHasAFareInForce() {
        load();

        LocalDate added = LocalDate.of(2026, 12, 23);
        assertThat(allOperators())
                .extracting(Operator::name, operator -> fares.findInForce(operator.id(), added).orElseThrow().amount())
                .containsExactlyInAnyOrder(
                        tuple("Willowbend Bus", Money.usd(200)),
                        tuple("Pebble Shuttle", Money.usd(150)),
                        tuple("Lantern Van", Money.usd(125)));
    }

    /** NET-06. */
    @Test
    void weekdaysAndWeekendsHaveDifferentSchedules() {
        load();

        assertThat(connections("Home", "Clinic", DayOfWeek.MONDAY))
                .hasSizeGreaterThan(connections("Home", "Clinic", DayOfWeek.SATURDAY).size());
    }

    /** NET-06: trips that PLN-03 can find before transfers exist. */
    @Test
    void everyOperatorHasDirectTripsEveryDay() {
        load();

        for (DayOfWeek day : DayOfWeek.values()) {
            assertThat(operatorsRunning("Home", "Campus", day)).containsExactly("Willowbend Bus");
            assertThat(operatorsRunning("Transfer Stop", "Clinic", day)).containsExactly("Pebble Shuttle");
            assertThat(operatorsRunning("Campus", "Clinic", day)).containsExactly("Lantern Van");
        }
    }

    /** NET-02 and NET-06: every demo stop has a description, and no two share one. */
    @Test
    void everyStopHasADescription() {
        load();

        assertThat(jdbc.sql("SELECT description FROM stops").query(String.class).list())
                .hasSize(6)
                .doesNotContainNull()
                .doesNotHaveDuplicates();
    }

    /** NET-06: one operator per mode, each with an address that can't be real. */
    @Test
    void eachOperatorRunsADifferentMode() {
        load();

        List<Operator> saved = allOperators();
        assertThat(saved).extracting(Operator::modes)
                .containsExactlyInAnyOrder(Set.of(BUS), Set.of(SHUTTLE), Set.of(VAN));
        assertThat(saved).extracting(Operator::contactEmail).allMatch(email -> email.endsWith(".example"));
    }

    /** NET-06: a restart never duplicates data. */
    @Test
    void loadingTwiceChangesNothing() {
        load();
        List<String> before = everyRow();

        load();

        assertThat(before).isNotEmpty();
        assertThat(everyRow()).isEqualTo(before);
    }

    /** NET-06: one row is enough to leave the network alone, whichever of the three it is. */
    @ParameterizedTest
    @ValueSource(strings = {"operator", "stop", "route"})
    void leavesANetworkWithDataAlone(String existing) {
        switch (existing) {
            case "operator" -> operators.save(new NewOperator("City Bus", Set.of(BUS), "info@operator.example"));
            case "stop" -> stop("Main Street");
            // Java can't save a route without an operator and stops, so this row bypasses the other two checks.
            case "route" -> insertOnlyARoute();
            default -> throw new IllegalArgumentException(existing);
        }
        List<String> before = everyRow();

        load();

        assertThat(before).isNotEmpty();
        assertThat(everyRow()).isEqualTo(before);
    }

    /** NET-06: everything loads in one transaction. */
    @Test
    void aFailurePartwayLeavesNothingBehind() {
        // Ids start at 1, so this lets the operators, stops, fares and the first 99 trips in.
        jdbc.sql("ALTER TABLE scheduled_trips ADD CONSTRAINT fail_partway CHECK (id < 100)").update();
        try {
            assertThatExceptionOfType(DataIntegrityViolationException.class)
                    .isThrownBy(this::load)
                    .withMessageContaining("fail_partway");
        } finally {
            jdbc.sql("ALTER TABLE scheduled_trips DROP CONSTRAINT fail_partway").update();
        }

        assertThat(everyRow()).isEmpty();
    }

    /** One ride on one trip. Times are in minutes after midnight. */
    private record Leg(
            String operator, TransportMode mode, String from, int departure, String to, int arrival, Money fare) {}

    private record Connection(Leg first, Leg second) {}

    private void assertLeavesHourly(String from, String to, DayOfWeek day, int firstBy, int lastFrom) {
        List<Integer> departures = connections(from, to, day).stream()
                .map(connection -> connection.first().departure())
                .distinct()
                .sorted()
                .toList();

        assertThat(departures).as("%s to %s, %s", from, to, day).isNotEmpty();
        assertThat(departures.getFirst()).as("%s to %s, %s", from, to, day).isLessThanOrEqualTo(firstBy);
        assertThat(departures.getLast()).as("%s to %s, %s", from, to, day).isGreaterThanOrEqualTo(lastFrom);
        for (int i = 1; i < departures.size(); i++) {
            assertThat(departures.get(i) - departures.get(i - 1))
                    .as("%s to %s, %s", from, to, day)
                    .isLessThanOrEqualTo(60);
        }
    }

    private void load() {
        demoNetwork.run(null);
    }

    /** Pairs of legs that change between operators at a shared stop, with enough time to change but no long wait. */
    private List<Connection> connections(String from, String to, DayOfWeek day) {
        List<Connection> found = new ArrayList<>();
        for (String sharedStop : jdbc.sql("SELECT name FROM stops").query(String.class).list()) {
            for (Leg first : legs(from, sharedStop, day)) {
                for (Leg second : legs(sharedStop, to, day)) {
                    int wait = second.departure() - first.arrival();
                    if (!first.operator().equals(second.operator())
                            && wait >= MINUTES_TO_CHANGE
                            && wait <= LONGEST_WAIT) {
                        found.add(new Connection(first, second));
                    }
                }
            }
        }
        return found;
    }

    /** Every ride from one stop to another without changing. The demo town has no loops. */
    private List<Leg> legs(String from, String to, DayOfWeek day) {
        LocalDate date = LocalDate.of(2027, 3, 1).with(TemporalAdjusters.nextOrSame(day));
        List<Leg> found = new ArrayList<>();
        for (Route route : allRoutes()) {
            List<String> names = route.stops().stream().map(Stop::name).toList();
            int start = names.indexOf(from);
            int end = names.indexOf(to);
            if (start < 0 || end <= start) {
                continue;
            }
            String operator = operators.findById(route.operatorId()).orElseThrow().name();
            Money fare = fares.findInForce(route.operatorId(), date).orElseThrow().amount();
            for (ScheduledTrip trip : trips.findByRouteAndDate(route.id(), date)) {
                found.add(new Leg(
                        operator, route.mode(), from, trip.stopMinutes().get(start), to,
                        trip.stopMinutes().get(end), fare));
            }
        }
        return found;
    }

    private Set<String> operatorsRunning(String from, String to, DayOfWeek day) {
        return legs(from, to, day).stream().map(Leg::operator).collect(Collectors.toSet());
    }

    private List<Long> operatorsServing(String stop) {
        return allRoutes().stream()
                .filter(route -> route.stops().stream().anyMatch(s -> s.name().equals(stop)))
                .map(Route::operatorId)
                .distinct()
                .toList();
    }

    private List<Route> allRoutes() {
        return jdbc.sql("SELECT id FROM routes").query(Long.class).list().stream()
                .map(id -> routes.findById(id).orElseThrow())
                .toList();
    }

    private List<Operator> allOperators() {
        return jdbc.sql("SELECT id FROM operators").query(Long.class).list().stream()
                .map(id -> operators.findById(id).orElseThrow())
                .toList();
    }

    private void insertOnlyARoute() {
        // Switches foreign keys off for this statement's transaction only.
        jdbc.sql("""
                        DO $$ BEGIN
                            SET LOCAL session_replication_role = replica;
                            INSERT INTO routes (operator_id, mode) VALUES (1, 'BUS');
                        END $$""")
                .update();
    }

    /** The full contents of the network tables. */
    private List<String> everyRow() {
        return TABLES.stream()
                .flatMap(table -> jdbc
                        .sql("SELECT '" + table + " ' || t::text FROM " + table + " t ORDER BY 1")
                        .query(String.class)
                        .list()
                        .stream())
                .toList();
    }

    private static int at(int hour, int minute) {
        return hour * 60 + minute;
    }
}
