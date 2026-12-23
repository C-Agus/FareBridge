package com.farebridge.network;

import static com.farebridge.network.TransportMode.BUS;
import static com.farebridge.network.TransportMode.SHUTTLE;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;

import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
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
        Stop saved = stops.save(new NewStop("Edge", latitude, longitude));

        assertThat(saved).isEqualTo(new Stop(saved.id(), "Edge", latitude, longitude));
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
                .isThrownBy(() -> stops.save(new NewStop("Nowhere", latitude, longitude)))
                .satisfies(e -> assertThat(e.problems()).singleElement().asString().startsWith(wrong + " must be"));
        assertThat(rowsIn("stops")).isZero();
    }

    /** NET-02: PostgreSQL can't store NUL, so Java has to catch it to avoid a raw SQL error. */
    @Test
    void rejectsANulCharacterInTheName() {
        assertThatExceptionOfType(ValidationException.class)
                .isThrownBy(() -> stops.save(new NewStop("A\0", 0, 0)))
                .satisfies(e -> assertThat(e.problems()).containsExactly("A stop's name can't contain a NUL character"));
    }

    /** NET-02: a stop has a name. */
    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {"", " \t"})
    void rejectsAStopWithoutAName(String name) {
        assertThatExceptionOfType(ValidationException.class)
                .isThrownBy(() -> stops.save(new NewStop(name, 0, 0)))
                .satisfies(e -> assertThat(e.problems()).containsExactly("A stop needs a name"));
        assertThat(rowsIn("stops")).isZero();
    }
}
