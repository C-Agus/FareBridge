package com.farebridge.network;

import static com.farebridge.network.TransportMode.BUS;
import static com.farebridge.network.TransportMode.SHUTTLE;
import static com.farebridge.network.TransportMode.VAN;
import static java.time.DayOfWeek.FRIDAY;
import static java.time.DayOfWeek.MONDAY;
import static java.time.DayOfWeek.SATURDAY;
import static java.time.DayOfWeek.SUNDAY;

import com.farebridge.money.Money;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.stream.IntStream;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBooleanProperty;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Loads the fictional town of Willowbend when the API starts (NET-06, D16). Only if the setting
 * {@code farebridge.load-demo-network} is on, and only into an empty network.
 *
 * <p>The README has a summary of this data. Keep the two in step.
 */
@Component
@ConditionalOnBooleanProperty("farebridge.load-demo-network")
class DemoNetwork implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(DemoNetwork.class);

    private static final Set<DayOfWeek> WEEKDAYS = EnumSet.range(MONDAY, FRIDAY);
    private static final Set<DayOfWeek> WEEKENDS = EnumSet.of(SATURDAY, SUNDAY);

    /** A fixed date in the past, so that every date a rider can search has a fare. */
    private static final LocalDate FARES_FROM = LocalDate.of(2026, 1, 1);

    private static final String TIME_ZONE = "America/New_York";

    private final JdbcClient jdbc;
    private final OperatorRepository operators;
    private final StopRepository stops;
    private final RouteRepository routes;
    private final ScheduledTripRepository trips;
    private final OperatorFareRepository fares;

    DemoNetwork(
            JdbcClient jdbc,
            OperatorRepository operators,
            StopRepository stops,
            RouteRepository routes,
            ScheduledTripRepository trips,
            OperatorFareRepository fares) {
        this.jdbc = jdbc;
        this.operators = operators;
        this.stops = stops;
        this.routes = routes;
        this.trips = trips;
        this.fares = fares;
    }

    /** Loads everything or nothing. A failure also stops the API from starting. */
    @Override
    @Transactional
    public void run(ApplicationArguments arguments) {
        if (networkHasData()) {
            log.info("Skipped the demo network: this database already has operators, stops or routes");
            return;
        }
        load();
        log.info("Loaded the demo network");
    }

    private boolean networkHasData() {
        return jdbc.sql("""
                        SELECT EXISTS (SELECT FROM operators)
                            OR EXISTS (SELECT FROM stops)
                            OR EXISTS (SELECT FROM routes)""")
                .query(Boolean.class)
                .single();
    }

    private void load() {
        long home = stop("Home", "Maple Street, residential side", 30.4400, -84.3200);
        long transferStop = stop("Transfer Stop", "Central Square, shared bay", 30.4400, -84.2800);
        long campus = stop("Campus", "College Avenue, main gate", 30.4400, -84.2500);
        long library = stop("Library", "Elm Street, main entrance", 30.4550, -84.2750);
        long clinic = stop("Clinic", "Hill Road, front entrance", 30.4700, -84.2700);
        long riverside = stop("Riverside", "River Road, by the footbridge", 30.4550, -84.2550);

        // Home and Clinic are the demo endpoints. Never let one operator serve both: the demo needs a transfer.
        long bus = operator("Willowbend Bus", BUS, "info@willowbend-bus.example", 200);
        long shuttle = operator("Pebble Shuttle", SHUTTLE, "info@pebble-shuttle.example", 150);
        long van = operator("Lantern Van", VAN, "info@lantern-van.example", 125);

        // Each schedule line: the days, the first and last departure, how many minutes apart the departures
        // are, and the minutes from the start of the route to each stop.
        long busOut = route(bus, BUS, home, transferStop, campus);
        schedule(busOut, WEEKDAYS, "06:05", "22:05", 30, 0, 15, 27);
        schedule(busOut, WEEKENDS, "07:05", "21:05", 60, 0, 15, 27);
        long busBack = route(bus, BUS, campus, transferStop, home);
        schedule(busBack, WEEKDAYS, "06:21", "22:21", 30, 0, 12, 27);
        schedule(busBack, WEEKENDS, "07:51", "21:51", 60, 0, 12, 27);

        // Leaves Transfer Stop 6 minutes after the bus from Home arrives. On the way back, the bus to Home
        // leaves 5 minutes after the shuttle arrives.
        long shuttleOut = route(shuttle, SHUTTLE, transferStop, library, clinic);
        schedule(shuttleOut, WEEKDAYS, "06:26", "22:26", 30, 0, 6, 13);
        schedule(shuttleOut, WEEKENDS, "07:26", "21:26", 60, 0, 6, 13);
        long shuttleBack = route(shuttle, SHUTTLE, clinic, library, transferStop);
        schedule(shuttleBack, WEEKDAYS, "06:15", "22:15", 30, 0, 7, 13);
        schedule(shuttleBack, WEEKENDS, "07:45", "21:45", 60, 0, 7, 13);

        // A slower, cheaper way between Home and Clinic, changing from the bus at Campus.
        long vanOut = route(van, VAN, campus, riverside, clinic);
        schedule(vanOut, WEEKDAYS, "06:40", "21:40", 60, 0, 10, 20);
        schedule(vanOut, WEEKENDS, "07:40", "21:40", 120, 0, 10, 20);
        long vanBack = route(van, VAN, clinic, riverside, campus);
        schedule(vanBack, WEEKDAYS, "07:10", "22:10", 60, 0, 10, 20);
        schedule(vanBack, WEEKENDS, "08:10", "20:10", 120, 0, 10, 20);
    }

    private long stop(String name, String description, double latitude, double longitude) {
        return stops.save(new NewStop(name, description, latitude, longitude, TIME_ZONE)).id();
    }

    private long operator(String name, TransportMode mode, String contactEmail, long fareInCents) {
        long id = operators.save(new NewOperator(name, Set.of(mode), contactEmail)).id();
        fares.save(new OperatorFare(id, FARES_FROM, Money.usd(fareInCents)));
        return id;
    }

    private long route(long operatorId, TransportMode mode, Long... stopIds) {
        return routes.save(new NewRoute(operatorId, mode, List.of(stopIds))).id();
    }

    private void schedule(
            long routeId, Set<DayOfWeek> days, String first, String last, int minutesApart, int... minutesToStops) {
        for (int start = minuteOfDay(first); start <= minuteOfDay(last); start += minutesApart) {
            int departure = start;
            List<Integer> stopMinutes =
                    IntStream.of(minutesToStops).mapToObj(minutes -> departure + minutes).toList();
            trips.save(new NewScheduledTrip(routeId, days, stopMinutes));
        }
    }

    private static int minuteOfDay(String time) {
        return LocalTime.parse(time).toSecondOfDay() / 60;
    }
}
