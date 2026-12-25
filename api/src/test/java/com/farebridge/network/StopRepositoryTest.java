package com.farebridge.network;

import static com.farebridge.network.TransportMode.BUS;
import static com.farebridge.network.TransportMode.SHUTTLE;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;

import com.farebridge.validation.ValidationException;
import java.time.ZoneId;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

/** NET-02: store stops, including stops shared between operators. */
class StopRepositoryTest extends NetworkTest {

    /** NET-02, criterion 1. */
    @Test
    void twoOperatorsRoutesReferenceTheSameStop() {
        long cityBus = operators.save(new NewOperator("City Bus", Set.of(BUS), "info@citybus.example")).id();
        long shuttle = operators.save(new NewOperator("Hill Shuttle", Set.of(SHUTTLE), "hi@hill.example")).id();
        long depot = stop("Depot");
        long townSquare = stop("Town Square");
        long hilltop = stop("Hilltop");
        long busRoute = routes.save(new NewRoute(cityBus, BUS, List.of(depot, townSquare))).id();
        long shuttleRoute = routes.save(new NewRoute(shuttle, SHUTTLE, List.of(townSquare, hilltop))).id();

        Stop onTheBus = routes.findById(busRoute).orElseThrow().stops().getLast();
        Stop onTheShuttle = routes.findById(shuttleRoute).orElseThrow().stops().getFirst();

        assertThat(onTheBus.id()).isEqualTo(townSquare);
        assertThat(onTheShuttle).isEqualTo(onTheBus);
        assertThat(rowsIn("stops")).isEqualTo(3);
    }

    /** NET-02, criterion 2: the limits themselves are valid. */
    @ParameterizedTest
    @CsvSource({"90, 180", "-90, -180", "0, 0"})
    void acceptsCoordinatesUpToTheLimits(double latitude, double longitude) {
        Stop saved = stops.save(new NewStop("Edge", null, latitude, longitude, EASTERN));

        assertThat(saved).isEqualTo(new Stop(saved.id(), "Edge", null, latitude, longitude, ZoneId.of(EASTERN)));
        assertThat(stops.findById(saved.id())).contains(saved);
    }

    /** NET-02, criterion 2: just past each limit is not. */
    @ParameterizedTest
    @CsvSource({
        "90.0000001, 0, Latitude",
        "-90.0000001, 0, Latitude",
        "NaN, 0, Latitude",
        "0, 180.0000001, Longitude",
        "0, -180.0000001, Longitude",
        "0, NaN, Longitude"
    })
    void rejectsCoordinatesPastTheLimits(double latitude, double longitude, String wrong) {
        assertThatExceptionOfType(ValidationException.class)
                .isThrownBy(() -> stops.save(new NewStop("Nowhere", null, latitude, longitude, EASTERN)))
                .satisfies(e -> assertThat(e.problems()).singleElement().asString().startsWith(wrong + " must be"));
        assertThat(rowsIn("stops")).isZero();
    }

    /** NET-02: PostgreSQL can't store NUL, so Java has to catch it to avoid a raw SQL error. */
    @Test
    void rejectsANulCharacterInTheName() {
        assertThatExceptionOfType(ValidationException.class)
                .isThrownBy(() -> stops.save(new NewStop("A\0", null, 0, 0, EASTERN)))
                .satisfies(e -> assertThat(e.problems()).containsExactly("A stop's name can't contain a NUL character"));
    }

    /** NET-02: a stop has a name. */
    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {"", " \t"})
    void rejectsAStopWithoutAName(String name) {
        assertThatExceptionOfType(ValidationException.class)
                .isThrownBy(() -> stops.save(new NewStop(name, null, 0, 0, EASTERN)))
                .satisfies(e -> assertThat(e.problems()).containsExactly("A stop needs a name"));
        assertThat(rowsIn("stops")).isZero();
    }

    /** NET-02, criterion 3. A blank description counts as none. */
    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = " \t")
    void acceptsAStopWithoutADescription(String none) {
        Stop saved = stops.save(new NewStop("Main St", none, 0, 0, EASTERN));

        assertThat(saved.description()).isNull();
        assertThat(stops.findById(saved.id())).contains(saved);
    }

    /** NET-02, criterion 4. */
    @Test
    void acceptsTheSameNameWithADifferentDescription() {
        stops.save(new NewStop("Main St", null, 0, 0, EASTERN));
        stops.save(new NewStop("Main St", "Northbound side", 0, 0, EASTERN));
        Stop southbound = stops.save(new NewStop("Main St", " Southbound side ", 0, 0, EASTERN));

        assertThat(rowsIn("stops")).isEqualTo(3);
        assertThat(southbound.description()).isEqualTo("Southbound side");
    }

    /** NET-02, criterion 5. Spaces at the ends don't make a description different. */
    @ParameterizedTest
    @ValueSource(strings = {"Northbound side", " Northbound side\n"})
    void rejectsTheSameNameAndDescription(String description) {
        stops.save(new NewStop("Main St", "Northbound side", 0, 0, EASTERN));

        assertThatExceptionOfType(ValidationException.class)
                .isThrownBy(() -> stops.save(new NewStop("Main St", description, 1, 1, EASTERN)))
                .satisfies(e -> assertThat(e.problems())
                        .containsExactly("There is already a stop named Main St with the description Northbound side"));
        assertThat(rowsIn("stops")).isEqualTo(1);
    }

    /** NET-02, criterion 6. A blank description counts as none. */
    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = " \t")
    void rejectsASecondStopWithTheSameNameWhenNeitherHasADescription(String none) {
        stops.save(new NewStop("Main St", null, 0, 0, EASTERN));

        assertThatExceptionOfType(ValidationException.class)
                .isThrownBy(() -> stops.save(new NewStop("Main St", none, 1, 1, EASTERN)))
                .satisfies(e -> assertThat(e.problems())
                        .containsExactly("There is already a stop named Main St without a description, so this one"
                                + " needs one"));
        assertThat(rowsIn("stops")).isEqualTo(1);
    }

    /** NET-02: as for the name. */
    @Test
    void rejectsANulCharacterInTheDescription() {
        assertThatExceptionOfType(ValidationException.class)
                .isThrownBy(() -> stops.save(new NewStop("A", "B\0", 0, 0, EASTERN)))
                .satisfies(e -> assertThat(e.problems())
                        .containsExactly("A stop's description can't contain a NUL character"));
    }

    /** NET-02: up to 200 characters each, and spaces around a description don't count. */
    @Test
    void limitsTheLengthOfNamesAndDescriptions() {
        String longest = "\uD83D\uDE8C".repeat(200);
        stops.save(new NewStop(longest, " " + longest + " ", 0, 0, EASTERN));

        assertThatExceptionOfType(ValidationException.class)
                .isThrownBy(() -> stops.save(new NewStop(longest + "x", longest + "x", 0, 0, EASTERN)))
                .satisfies(e -> assertThat(e.problems())
                        .containsExactly(
                                "A stop's name can't be longer than 200 characters",
                                "A stop's description can't be longer than 200 characters"));
    }

    /** NET-02, criterion 7: names of places are fine, also with two levels or a hyphen. */
    @ParameterizedTest
    @ValueSource(strings = {"America/Chicago", "America/Indiana/Knox", "America/Port-au-Prince", "Europe/Madrid"})
    void savesTheTimeZone(String timeZone) {
        Stop saved = stops.save(new NewStop("Depot", null, 0, 0, timeZone));

        assertThat(saved.timeZone()).isEqualTo(ZoneId.of(timeZone));
        assertThat(stops.findById(saved.id())).contains(saved);
        assertThat(stops.search("Depot", 1)).containsExactly(saved.summary());
    }

    /** NET-02, criterion 7. */
    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = " \t")
    void rejectsAStopWithoutATimeZone(String none) {
        assertTimeZoneRejected(none, "A stop needs a time zone");
    }

    /** NET-02, criterion 7: Java knows most of these, but they aren't places, or not written as IANA does. */
    @ParameterizedTest
    @ValueSource(strings = {
        "UTC-5", "EST", "Etc/GMT+5", "-05:00", "UTC", "GMT", "Z", "EST5EDT", "US/Eastern", "SystemV/EST5",
        "America/Willowbend", "America/Foo5", "america/new_york", " America/New_York", "America/New_York\0", "New York"
    })
    void rejectsATimeZoneThatIsNotAPlace(String timeZone) {
        assertTimeZoneRejected(
                timeZone, "A stop's time zone must be the name of a place, such as America/New_York, but was " + timeZone);
    }

    /** NET-02: whatever passes the check in Java, PostgreSQL also accepts. Otherwise it would be a raw SQL error. */
    @Test
    void theDatabaseAcceptsEveryPlaceThatJavaKnows() {
        List<String> places = ZoneId.getAvailableZoneIds().stream()
                .filter(name -> name.contains("/") && !name.matches("(Etc|SystemV|US|Canada|Mexico|Brazil|Chile)/.*"))
                .toList();

        places.forEach(place -> stops.save(new NewStop(place, null, 0, 0, place)));

        assertThat(places).hasSizeGreaterThan(400);
        assertThat(rowsIn("stops")).isEqualTo(places.size());
    }

    private void assertTimeZoneRejected(String timeZone, String problem) {
        assertThatExceptionOfType(ValidationException.class)
                .isThrownBy(() -> stops.save(new NewStop("Depot", null, 0, 0, timeZone)))
                .satisfies(e -> assertThat(e.problems()).containsExactly(problem));
        assertThat(rowsIn("stops")).isZero();
    }

    /** NET-02, criteria 1 and 7: a route's stops come with their descriptions and time zones. */
    @Test
    void aRoutesStopsHaveTheirDescriptionsAndTimeZones() {
        long cityBus = operators.save(new NewOperator("City Bus", Set.of(BUS), "info@citybus.example")).id();
        Stop north = stops.save(new NewStop("Main St", "Northbound side", 0, 0, EASTERN));
        Stop depot = stops.save(new NewStop("Depot", null, 0, 0, CENTRAL));

        assertThat(routes.save(new NewRoute(cityBus, BUS, List.of(north.id(), depot.id()))).stops())
                .containsExactly(north, depot);
    }
}
