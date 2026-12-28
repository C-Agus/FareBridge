package com.farebridge.planning;

import static com.farebridge.network.TransportMode.BUS;
import static java.time.DayOfWeek.MONDAY;
import static java.time.DayOfWeek.TUESDAY;
import static org.assertj.core.api.Assertions.assertThat;

import com.farebridge.money.Money;
import com.farebridge.network.NetworkTest;
import com.farebridge.network.NewOperator;
import com.farebridge.network.NewRoute;
import com.farebridge.network.NewScheduledTrip;
import com.farebridge.network.OperatorFare;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;

/** BKG-03: the ride that a rider picked in a search can be found again, exactly. */
class ItinerariesTest extends NetworkTest {

    private static final LocalDate MONDAY_4 = LocalDate.of(2027, 1, 4);

    @Autowired
    Itineraries itineraries;

    @Autowired
    TripSearch search;

    private long bus;
    private long a;
    private long b;
    private long c;

    @BeforeEach
    void saveAnOperatorAndStops() {
        bus = operators.save(new NewOperator("City Bus", Set.of(BUS), "info@operator.example")).id();
        fares.save(new OperatorFare(bus, LocalDate.of(2020, 1, 1), Money.usd(200)));
        a = stop("A");
        b = stop("B", CENTRAL);
        c = stop("C");
    }

    /** On a loop and across midnight and time zones, where a stop and a date alone would be ambiguous. */
    @Test
    void findsExactlyWhatTheSearchListed() {
        trip(Set.of(MONDAY, TUESDAY), List.of(a, b, a, b, c), 1400, 1430, 1445, 1460, 1470);

        List<Itinerary> listed = Stream.of(MONDAY_4, MONDAY_4.plusDays(1))
                .flatMap(date -> Stream.of(
                        search.search(b, c, date.atTime(21, 0), null), search.search(a, b, date.atTime(23, 0), null)))
                .flatMap(result -> result.itineraries().stream())
                .toList();

        assertThat(listed).hasSize(4).allSatisfy(itinerary -> assertThat(
                        itineraries.find(itinerary.legs().stream().map(Leg::ride).toList()))
                .contains(itinerary));
    }

    /** Trip 1 starts on Mondays and has positions 1 to 3. */
    @ParameterizedTest
    @CsvSource({
        "1, 2027-01-04, 1, 3, true",
        "2, 2027-01-04, 1, 3, false", // no such trip
        "1, 2027-01-05, 1, 3, false", // a Tuesday
        "1, 2027-01-04, 3, 1, false", // backwards
        "1, 2027-01-04, 2, 2, false",
        "1, 2027-01-04, 0, 3, false",
        "1, 2027-01-04, 1, 4, false"
    })
    void onlyFindsRidesThatExist(long tripId, LocalDate date, int board, int alight, boolean found) {
        trip(Set.of(MONDAY), List.of(a, b, c), 540, 550, 560);

        assertThat(itineraries.find(List.of(new RideId(tripId, date, board, alight))).isPresent())
                .isEqualTo(found);
    }

    /** Each day has its own column, so each is tried. */
    @ParameterizedTest
    @EnumSource(DayOfWeek.class)
    void aRideIsOnlyFoundOnItsRunningDay(DayOfWeek runs) {
        trip(Set.of(runs), List.of(a, b), 540, 550);

        for (int day = 0; day < 7; day++) {
            LocalDate date = MONDAY_4.plusDays(day);
            assertThat(itineraries.find(List.of(new RideId(1, date, 1, 2))).isPresent())
                    .as(date.getDayOfWeek().name())
                    .isEqualTo(date.getDayOfWeek() == runs);
        }
    }

    @Test
    void aSuspendedOperatorsRideIsNotFound() {
        trip(Set.of(MONDAY), List.of(a, b), 540, 550);
        RideId ride = new RideId(1, MONDAY_4, 1, 2);
        assertThat(itineraries.find(List.of(ride))).isPresent();

        jdbc.sql("UPDATE operators SET status = 'SUSPENDED'").update();

        assertThat(itineraries.find(List.of(ride))).isEmpty();
    }

    /** It must never look free (D19). */
    @Test
    void aRideWithoutAFareIsNotFound() {
        trip(Set.of(MONDAY), List.of(a, b), 540, 550);
        jdbc.sql("DELETE FROM operator_fares").update();

        assertThat(itineraries.find(List.of(new RideId(1, MONDAY_4, 1, 2)))).isEmpty();
    }

    /** Trip 1 takes the rider from A to B at 9:10. Trip 2 goes on from there, and the others can't. */
    @Test
    void ridesMustFollowEachOther() {
        trip(Set.of(MONDAY), List.of(a, b), 540, 550);
        trip(Set.of(MONDAY), List.of(b, c), 490, 500); // 9:10 in Eastern Time
        trip(Set.of(MONDAY), List.of(b, c), 489, 500); // a minute too early
        trip(Set.of(MONDAY), List.of(a, c), 560, 570); // from another stop
        RideId first = new RideId(1, MONDAY_4, 1, 2);
        RideId second = new RideId(2, MONDAY_4, 1, 2);

        assertThat(itineraries.find(List.of(first, second))).hasValueSatisfying(found -> {
            assertThat(found.legs()).extracting(Leg::ride).containsExactly(first, second);
            assertThat(found.total()).isEqualTo(Money.usd(400));
        });
        assertThat(itineraries.find(List.of(second, first))).isEmpty();
        assertThat(itineraries.find(List.of(first, new RideId(3, MONDAY_4, 1, 2)))).isEmpty();
        assertThat(itineraries.find(List.of(first, new RideId(4, MONDAY_4, 1, 2)))).isEmpty();
        assertThat(itineraries.find(List.of())).isEmpty();
    }

    private void trip(Set<DayOfWeek> days, List<Long> stopIds, Integer... stopMinutes) {
        long route = routes.save(new NewRoute(bus, BUS, stopIds)).id();
        trips.save(new NewScheduledTrip(route, days, List.of(stopMinutes)));
    }
}
