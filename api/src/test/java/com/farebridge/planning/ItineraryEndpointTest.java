package com.farebridge.planning;

import static com.farebridge.network.TransportMode.BUS;
import static com.farebridge.network.TransportMode.SHUTTLE;
import static java.time.DayOfWeek.FRIDAY;
import static java.time.DayOfWeek.MONDAY;
import static java.time.DayOfWeek.SATURDAY;
import static java.time.DayOfWeek.SUNDAY;
import static java.time.DayOfWeek.TUESDAY;
import static org.assertj.core.api.Assertions.assertThat;

import com.farebridge.ApiTest;
import com.farebridge.money.Money;
import com.farebridge.network.NewOperator;
import com.farebridge.network.NewRoute;
import com.farebridge.network.NewScheduledTrip;
import com.farebridge.network.NewStop;
import com.farebridge.network.OperatorFare;
import com.farebridge.network.TransportMode;
import java.net.http.HttpResponse;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.databind.JsonNode;

/** PLN-03, PLN-05 and PLN-06 (API half), and NFR-03: GET /api/itineraries. */
class ItineraryEndpointTest extends ApiTest {

    private static final Set<DayOfWeek> EVERY_DAY = EnumSet.allOf(DayOfWeek.class);
    private static final Set<DayOfWeek> WEEKDAYS = EnumSet.range(MONDAY, FRIDAY);
    private static final LocalDate FARES_FROM = LocalDate.of(2020, 1, 1);

    // 2027-01-04 is a Monday.
    private static final String MONDAY_4 = "2027-01-04";
    private static final String TUESDAY_5 = "2027-01-05";
    private static final String FRIDAY_8 = "2027-01-08";
    private static final String SATURDAY_9 = "2027-01-09";

    private long bus;
    private long a;
    private long b;
    private long c;

    @BeforeEach
    void saveAnOperatorAndStops() {
        bus = operator("City Bus", BUS, 200);
        a = stop("A");
        b = stop("B");
        c = stop("C");
    }

    /**
     * PLN-03, criterion 1. The whole response, exactly, because PLN-04 will add legs to this same
     * format.
     */
    @Test
    void listsADirectTripWithItsTimesOperatorModeAndFare() {
        long square = stops.save(new NewStop("Square", "North side", 30, -84, CENTRAL)).id();
        trip(route(bus, a, b, square), EVERY_DAY, 540, 550, 565);

        HttpResponse<String> response = search(b, square, MONDAY_4, "09:00");

        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(response.body()).isEqualTo("""
                {"window":{"from":"2027-01-04T09:00:00-05:00","until":"2027-01-04T12:00:00-05:00"},\
                "itineraries":[{"legs":[{\
                "ride":{"tripId":1,"startDate":"2027-01-04","boardPosition":2,"alightPosition":3},\
                "operator":{"id":1,"name":"City Bus"},"mode":"BUS",\
                "from":{"id":2,"name":"B","description":null,"timeZone":"America/New_York"},\
                "to":{"id":4,"name":"Square","description":"North side","timeZone":"America/Chicago"},\
                "departure":"2027-01-04T09:10:00-05:00","arrival":"2027-01-04T08:25:00-06:00",\
                "fare":{"cents":200,"currency":"USD"}}],\
                "total":{"cents":200,"currency":"USD"}}]}""");
    }

    /** NFR-03, criterion 2: every amount in a real response, wherever it is. */
    @Test
    void everyAmountIsIntegerCentsWithACurrencyCode() {
        trip(route(bus, a, b), EVERY_DAY, 540, 550);
        trip(route(operator("Free Shuttle", SHUTTLE, 0), a, b), EVERY_DAY, 541, 551);

        JsonNode response = parse(search(a, b, MONDAY_4, "09:00"));

        List<JsonNode> amounts = new ArrayList<>();
        for (JsonNode itinerary : response.get("itineraries")) {
            amounts.add(itinerary.get("total"));
            itinerary.get("legs").forEach(leg -> amounts.add(leg.get("fare")));
        }
        assertThat(amounts).hasSize(4).allSatisfy(amount -> {
            assertThat(amount.propertyNames()).containsExactlyInAnyOrder("cents", "currency");
            assertThat(amount.get("cents").isIntegralNumber()).isTrue();
            assertThat(amount.get("currency").stringValue()).isEqualTo("USD");
        });
        assertThat(amounts).extracting(amount -> amount.get("cents").longValue()).containsExactly(200L, 200L, 0L, 0L);
        // No other number in the response has a fraction, so no amount hides under another name.
        assertThat(response.toString()).doesNotContainPattern("\\d\\.\\d");
    }

    /** PLN-03, criterion 1: both ends of the three hours count, and the minutes next to them don't. */
    @Test
    void theWindowIncludesBothEnds() {
        long route = route(bus, a, b);
        for (int departure : new int[] {539, 540, 720, 721}) {
            trip(route, EVERY_DAY, departure, departure + 10);
        }

        assertThat(departures(a, b, MONDAY_4, "09:00")).containsExactly("2027-01-04T09:00:00", "2027-01-04T12:00:00");
    }

    /** PLN-03: the window counts from the rider's stop, not from the start of the trip. */
    @Test
    void theTimeThatCountsIsTheOneAtTheRidersStop() {
        trip(route(bus, a, b, c), EVERY_DAY, 500, 545, 560);

        assertThat(departures(b, c, MONDAY_4, "09:00")).containsExactly("2027-01-04T09:05:00");
        assertThat(departures(a, c, MONDAY_4, "09:00")).isEmpty();
    }

    /** PLN-03: before midnight. The window reaches the next day's trips, up to and including its end. */
    @Test
    void theWindowCrossesMidnight() {
        long route = route(bus, a, b);
        trip(route, Set.of(MONDAY), 1410, 1420);
        trip(route, Set.of(TUESDAY), 0, 10);
        trip(route, Set.of(TUESDAY), 120, 130);
        trip(route, Set.of(TUESDAY), 121, 131);
        // The right times on the wrong day.
        trip(route, Set.of(MONDAY), 60, 70);

        assertThat(departures(a, b, MONDAY_4, "23:00"))
                .containsExactly("2027-01-04T23:30:00", "2027-01-05T00:00:00", "2027-01-05T02:00:00");
    }

    /** PLN-03: after midnight. A trip that started the day before has that day's running days, but real dates. */
    @Test
    void aSearchAfterMidnightFindsTripsThatStartedTheDayBefore() {
        // Leaves A at 23:50 on Friday, B at 00:10 on Saturday, and reaches C at 00:30.
        trip(route(bus, a, b, c), WEEKDAYS, 1430, 1450, 1470);

        JsonNode leg = onlyLeg(search(b, c, SATURDAY_9, "00:05"));

        assertThat(leg.get("departure").stringValue()).isEqualTo("2027-01-09T00:10:00-05:00");
        assertThat(leg.get("arrival").stringValue()).isEqualTo("2027-01-09T00:30:00-05:00");
        // Monday's early hours belong to Sunday, when the trip doesn't run.
        assertThat(departures(b, c, MONDAY_4, "00:05")).isEmpty();
    }

    /** PLN-03: the same trip, found by a search from before midnight. */
    @Test
    void aSearchBeforeMidnightFindsATripBoardedAfterIt() {
        trip(route(bus, a, b, c), WEEKDAYS, 1430, 1450, 1470);

        assertThat(departures(b, c, FRIDAY_8, "23:55")).containsExactly("2027-01-09T00:10:00");
        assertThat(departures(a, c, FRIDAY_8, "23:45")).containsExactly("2027-01-08T23:50:00");
    }

    /** PLN-03: nothing limits how long a trip runs, so it may have started two days before. */
    @Test
    void findsATripThatStartedTwoDaysBefore() {
        trip(route(bus, a, b, c), Set.of(SATURDAY), 600, 2 * 1440 + 540, 2 * 1440 + 560);

        assertThat(departures(b, c, MONDAY_4, "09:00")).containsExactly("2027-01-04T09:00:00");
    }

    /** PLN-03. */
    @Test
    void weekdaysAndWeekendsHaveTheirOwnTrips() {
        long route = route(bus, a, b);
        trip(route, WEEKDAYS, 540, 550);
        trip(route, Set.of(SATURDAY, SUNDAY), 600, 610);

        assertThat(departures(a, b, FRIDAY_8, "09:00")).containsExactly("2027-01-08T09:00:00");
        assertThat(departures(a, b, SATURDAY_9, "09:00")).containsExactly("2027-01-09T10:00:00");
        assertThat(departures(a, b, "2027-01-10", "09:00")).containsExactly("2027-01-10T10:00:00");
        assertThat(departures(a, b, "2027-01-11", "09:00")).containsExactly("2027-01-11T09:00:00");
    }

    /** PLN-03, criterion 2: earliest arrival first, then the later departure. */
    @Test
    void sortsByArrivalThenByTheLaterDeparture() {
        long route = route(bus, a, b);
        trip(route, EVERY_DAY, 540, 600);
        trip(route, EVERY_DAY, 545, 590);
        trip(route, EVERY_DAY, 550, 600);
        trip(route, EVERY_DAY, 535, 610);
        trip(route, EVERY_DAY, 545, 600);

        assertThat(departures(a, b, MONDAY_4, "08:00"))
                .containsExactly(
                        "2027-01-04T09:05:00",
                        "2027-01-04T09:10:00",
                        "2027-01-04T09:05:00",
                        "2027-01-04T09:00:00",
                        "2027-01-04T08:55:00");
    }

    /** PLN-03, criterion 3. The other operator's trip is still listed. */
    @Test
    void aSuspendedOperatorsTripsAreNotListed() {
        trip(route(bus, a, b), EVERY_DAY, 540, 550);
        trip(route(operator("Hill Shuttle", SHUTTLE, 150), a, b), EVERY_DAY, 545, 555);
        jdbc.sql("UPDATE operators SET status = 'SUSPENDED' WHERE id = :id").param("id", bus).update();

        JsonNode leg = onlyLeg(search(a, b, MONDAY_4, "09:00"));

        assertThat(leg.get("operator").get("name").stringValue()).isEqualTo("Hill Shuttle");
        assertThat(leg.get("mode").stringValue()).isEqualTo("SHUTTLE");
    }

    /** PLN-03: a route is one way. */
    @Test
    void theWrongDirectionFindsNothing() {
        trip(route(bus, a, b, c), EVERY_DAY, 540, 550, 560);

        assertThat(departures(c, a, MONDAY_4, "09:00")).isEmpty();
        assertThat(departures(b, a, MONDAY_4, "09:00")).isEmpty();
    }

    /** PLN-03: a loop A, B, C, A. */
    @Test
    void aLoopCanBeRiddenBackToItsStart() {
        trip(route(bus, a, b, c, a), EVERY_DAY, 540, 550, 560, 570);

        assertThat(rides(a, c, MONDAY_4, "09:00")).containsExactly("09:00-09:20");
        assertThat(rides(c, a, MONDAY_4, "09:00")).containsExactly("09:20-09:30");
    }

    /** PLN-03: a trip that passes both stops twice is listed once, with the best way to ride it. */
    @ParameterizedTest
    @CsvSource({
        // The first time around arrives first.
        "09:00, 09:00-09:10",
        // It has left. Only the second time around is still possible.
        "09:05, 09:20-09:30"
    })
    void aLoopListsEachTripOnce(String time, String ride) {
        trip(route(bus, a, b, a, b), EVERY_DAY, 540, 550, 560, 570);

        assertThat(rides(a, b, MONDAY_4, time)).containsExactly(ride);
    }

    /** PLN-03: also when midnight falls between the two times around. */
    @Test
    void aLoopThatCrossesMidnightIsListedOnce() {
        trip(route(bus, a, b, a, b), EVERY_DAY, 1420, 1430, 1445, 1455);

        assertThat(rides(a, b, MONDAY_4, "23:30")).containsExactly("23:40-23:50");
    }

    /** PLN-03: A is passed twice before C. Boarding at the second one saves the rider a round trip. */
    @Test
    void aLoopIsBoardedAsLateAsPossible() {
        trip(route(bus, a, b, a, c), EVERY_DAY, 540, 550, 560, 570);

        assertThat(rides(a, c, MONDAY_4, "09:00")).containsExactly("09:20-09:30");
    }

    /** PLN-05, criterion 2, through the real search. */
    @Test
    void aFareChangeTomorrowDoesNotAffectToday() {
        trip(route(bus, a, b), EVERY_DAY, 540, 550);
        fares.save(new OperatorFare(bus, LocalDate.parse(TUESDAY_5), Money.usd(250)));

        assertThat(onlyFare(search(a, b, MONDAY_4, "09:00"))).isEqualTo(200);
        assertThat(onlyFare(search(a, b, TUESDAY_5, "09:00"))).isEqualTo(250);
    }

    /** PLN-05: the date that counts is the one on which the rider boards, not when the trip started. */
    @Test
    void aTripBoardedAfterMidnightHasTheNewDaysFare() {
        trip(route(bus, a, b, c), EVERY_DAY, 1430, 1450, 1470);
        fares.save(new OperatorFare(bus, LocalDate.parse(TUESDAY_5), Money.usd(250)));

        assertThat(onlyFare(search(a, c, MONDAY_4, "23:30"))).isEqualTo(200);
        assertThat(onlyFare(search(b, c, MONDAY_4, "23:30"))).isEqualTo(250);
    }

    /** PLN-05: no fare yet isn't free, so the trip isn't offered. A fare of zero is free, and is. */
    @Test
    void aTripWithoutAFareIsNotListed() {
        long newcomer = operators.save(new NewOperator("Newcomer", Set.of(BUS), "info@operator.example")).id();
        trip(route(newcomer, a, b), EVERY_DAY, 540, 550);
        fares.save(new OperatorFare(newcomer, LocalDate.parse(TUESDAY_5), Money.usd(0)));

        assertThat(departures(a, b, MONDAY_4, "09:00")).isEmpty();
        assertThat(onlyFare(search(a, b, TUESDAY_5, "09:00"))).isZero();
    }

    /** PLN-06 (API half): a normal answer, not an error. */
    @Test
    void noTripsIsAnEmptyList() {
        HttpResponse<String> response = search(a, b, MONDAY_4, "09:00");

        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(response.body()).isEqualTo("""
                {"window":{"from":"2027-01-04T09:00:00-05:00","until":"2027-01-04T12:00:00-05:00"},"itineraries":[]}""");
    }

    /** PLN-03: only the request says when. The API answers for any date, long gone or far away. */
    @ParameterizedTest
    @ValueSource(strings = {"2020-01-06", "9999-12-31"})
    void theServersClockDoesNotMatter(String date) {
        trip(route(bus, a, b), EVERY_DAY, 1430, 1440);

        assertThat(departures(a, b, date, "23:00")).containsExactly(date + "T23:50:00");
    }

    /** PLN-03, criterion 5 (API half), and NET-04, criterion 4. */
    @Test
    void eachTimeIsLocalToItsOwnStop() {
        long tallahassee = stop("Tallahassee", EASTERN);
        long marianna = stop("Marianna", CENTRAL);
        long pensacola = stop("Pensacola", CENTRAL);
        trip(route(bus, tallahassee, marianna, pensacola), EVERY_DAY, 540, 570, 720);

        assertThat(ridesWithOffsets(tallahassee, marianna, MONDAY_4, "09:00"))
                .containsExactly("09:00-05:00 to 08:30-06:00");
        assertThat(ridesWithOffsets(tallahassee, pensacola, MONDAY_4, "09:00"))
                .containsExactly("09:00-05:00 to 11:00-06:00");
    }

    /** PLN-01: the requested time is the origin's. This trip's stored times are in another zone. */
    @Test
    void theRequestedTimeIsLocalToTheOrigin() {
        long marianna = stop("Marianna", CENTRAL);
        long pensacola = stop("Pensacola", CENTRAL);
        trip(route(bus, a, marianna, pensacola), EVERY_DAY, 540, 570, 720);

        assertThat(ridesWithOffsets(marianna, pensacola, MONDAY_4, "08:30"))
                .containsExactly("08:30-06:00 to 11:00-06:00");
        assertThat(departures(marianna, pensacola, MONDAY_4, "08:31")).isEmpty();
        assertThat(departures(marianna, pensacola, MONDAY_4, "05:30")).hasSize(1);
        assertThat(departures(marianna, pensacola, MONDAY_4, "05:29")).isEmpty();
    }

    /** PLN-03 and PLN-05: a trip that starts on Saturday can leave a stop further west on Friday, at Friday's fare. */
    @Test
    void aTripCanBeBoardedOnTheDayBeforeItStarts() {
        long marianna = stop("Marianna", CENTRAL);
        long pensacola = stop("Pensacola", CENTRAL);
        trip(route(bus, a, marianna, pensacola), Set.of(SATURDAY), 10, 40, 100);
        fares.save(new OperatorFare(bus, LocalDate.parse(SATURDAY_9), Money.usd(250)));

        assertThat(departures(marianna, pensacola, FRIDAY_8, "23:00")).containsExactly("2027-01-08T23:40:00");
        assertThat(onlyFare(search(marianna, pensacola, FRIDAY_8, "23:00"))).isEqualTo(200);
        assertThat(departures(marianna, pensacola, SATURDAY_9, "23:00")).isEmpty();
        assertThat(onlyFare(search(a, pensacola, SATURDAY_9, "00:00"))).isEqualTo(250);
    }

    /** PLN-03: the search for the day a trip started works for the zones furthest from UTC, on both sides. */
    @ParameterizedTest
    @CsvSource({
        "Pacific/Kiritimati, Pacific/Pago_Pago",
        "Pacific/Pago_Pago, Pacific/Kiritimati",
        "Pacific/Kiritimati, Pacific/Kiritimati",
        "Pacific/Pago_Pago, Pacific/Pago_Pago"
    })
    void findsTripsAnywhereAtAnyTimeOfDay(String first, String second) {
        long start = stop("Start", first);
        long middle = stop("Middle", second);
        long end = stop("End", second);
        long route = route(bus, start, middle, end);
        // Leaves Start at midnight and at 23:59 on Monday, and Middle one minute or two days later.
        trip(route, Set.of(MONDAY), 0, 1, 10);
        trip(route, Set.of(MONDAY), 1439, 1439 + 2 * 1440, 1450 + 2 * 1440);
        LocalDate monday = LocalDate.parse(MONDAY_4);
        List<LocalDateTime> expected = List.of(
                localTime(monday.atTime(0, 1), first, second), localTime(monday.plusDays(2).atTime(23, 59), first, second));

        for (LocalDateTime departure : expected) {
            for (LocalDateTime searched : List.of(departure, departure.minusHours(3))) {
                assertThat(departures(middle, end, searched.toLocalDate().toString(), searched.toLocalTime().toString()))
                        .as("searched %s", searched)
                        .containsExactly(departure + ":00");
            }
        }
    }

    /**
     * NET-04, criterion 5, and PLN-03: the clocks change at 2:00 on Sunday 14 March and Sunday 7 November 2027. The
     * ride from 23:30 takes four hours on any night.
     */
    @ParameterizedTest
    @CsvSource({
        "2027-03-13, 23:30-05:00 to 04:30-04:00",
        "2027-11-06, 23:30-04:00 to 02:30-05:00",
        "2027-01-09, 23:30-05:00 to 03:30-05:00"
    })
    void aRideTakesAsLongAsEverWhenTheClocksChange(String saturday, String ride) {
        trip(route(bus, a, b), EVERY_DAY, 1410, 1410 + 240);

        assertThat(ridesWithOffsets(a, b, saturday, "23:00")).containsExactly(ride);
    }

    /** PLN-03: three hours are real hours too, and the window says so. */
    @ParameterizedTest
    @CsvSource({
        "2027-03-14, 00:30, '', 00:30-05:00, 04:30-04:00, 49",
        "2027-11-07, 00:30, '', 00:30-04:00, 02:30-05:00, 25",
        // A time that the clocks skip, and one that they repeat.
        "2027-03-14, 02:30, '', 03:30-04:00, 06:30-04:00, 43",
        "2027-11-07, 01:30, '', 01:30-04:00, 03:30-05:00, 25",
        // The offset says which of the two, and only matters for them.
        "2027-11-07, 01:30, -04:00, 01:30-04:00, 03:30-05:00, 25",
        "2027-11-07, 01:30, -05:00, 01:30-05:00, 04:30-05:00, 31",
        "2027-11-07, 00:30, -05:00, 00:30-04:00, 02:30-05:00, 25"
    })
    void theWindowIsThreeRealHours(
            String date, String time, String offset, String from, String until, int trips) {
        long route = route(bus, a, b);
        for (int departure = 0; departure < 600; departure += 5) {
            trip(route, EVERY_DAY, departure, departure + 1);
        }

        HttpResponse<String> response = search(a, b, date, time + (offset.isEmpty() ? "" : "&offset=" + offset));

        JsonNode window = parse(response).get("window");
        assertThat(timeAndOffset(window.get("from"))).isEqualTo(from);
        assertThat(timeAndOffset(window.get("until"))).isEqualTo(until);
        List<OffsetDateTime> departures = legs(response).stream()
                .map(leg -> OffsetDateTime.parse(leg.get("departure").stringValue()))
                .toList();
        assertThat(departures).hasSize(trips).isSorted().allSatisfy(departure -> assertThat(departure)
                .isBetween(
                        OffsetDateTime.parse(window.get("from").stringValue()),
                        OffsetDateTime.parse(window.get("until").stringValue())));
    }

    private static LocalDateTime localTime(LocalDateTime time, String zone, String otherZone) {
        return time.atZone(ZoneId.of(zone))
                .withZoneSameInstant(ZoneId.of(otherZone))
                .toLocalDateTime();
    }

    private long operator(String name, TransportMode mode, long cents) {
        long id = operators.save(new NewOperator(name, Set.of(mode), "info@operator.example")).id();
        fares.save(new OperatorFare(id, FARES_FROM, Money.usd(cents)));
        return id;
    }

    private long route(long operatorId, Long... stopIds) {
        TransportMode mode = operators.findById(operatorId).orElseThrow().modes().iterator().next();
        return routes.save(new NewRoute(operatorId, mode, List.of(stopIds))).id();
    }

    private void trip(long routeId, Set<DayOfWeek> days, Integer... stopMinutes) {
        trips.save(new NewScheduledTrip(routeId, days, List.of(stopMinutes)));
    }

    private HttpResponse<String> search(long from, long to, String date, String time) {
        return get("/api/itineraries?from=" + from + "&to=" + to + "&date=" + date + "&time=" + time);
    }

    private List<JsonNode> legs(HttpResponse<String> response) {
        assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
        List<JsonNode> legs = new ArrayList<>();
        for (JsonNode itinerary : parse(response).get("itineraries")) {
            assertThat(itinerary.get("legs")).hasSize(1);
            legs.add(itinerary.get("legs").get(0));
        }
        return legs;
    }

    private JsonNode onlyLeg(HttpResponse<String> response) {
        List<JsonNode> legs = legs(response);
        assertThat(legs).hasSize(1);
        return legs.getFirst();
    }

    private long onlyFare(HttpResponse<String> response) {
        return onlyLeg(response).get("fare").get("cents").longValue();
    }

    /** Without the offset, such as 2027-01-04T09:05:00. */
    private List<String> departures(long from, long to, String date, String time) {
        return legs(search(from, to, date, time)).stream()
                .map(leg -> leg.get("departure").stringValue().substring(0, 19))
                .toList();
    }

    /** With the offsets, such as "09:00-05:00 to 08:30-06:00". */
    private List<String> ridesWithOffsets(long from, long to, String date, String time) {
        return legs(search(from, to, date, time)).stream()
                .map(leg -> timeAndOffset(leg.get("departure")) + " to " + timeAndOffset(leg.get("arrival")))
                .toList();
    }

    private static String timeAndOffset(JsonNode dateTime) {
        String text = dateTime.stringValue();
        return text.substring(11, 16) + text.substring(19);
    }

    /** Such as 09:00-09:10. */
    private List<String> rides(long from, long to, String date, String time) {
        return legs(search(from, to, date, time)).stream()
                .map(leg -> leg.get("departure").stringValue().substring(11, 16) + "-"
                        + leg.get("arrival").stringValue().substring(11, 16))
                .toList();
    }
}
