package com.farebridge.network;

import com.farebridge.validation.ValidationException;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.TreeSet;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

/** Stores routes and their ordered stops (NET-03). */
@Repository
public class RouteRepository {

    private final JdbcClient jdbc;
    private final OperatorRepository operators;
    private final StopRepository stops;

    RouteRepository(JdbcClient jdbc, OperatorRepository operators, StopRepository stops) {
        this.jdbc = jdbc;
        this.operators = operators;
        this.stops = stops;
    }

    /** Saves the route and all its stops together, or nothing. */
    @Transactional
    public Route save(NewRoute route) {
        validate(route);
        long id = jdbc.sql("INSERT INTO routes (operator_id, mode) VALUES (:operatorId, :mode) RETURNING id")
                .param("operatorId", route.operatorId())
                .param("mode", route.mode().name())
                .query(Long.class)
                .single();
        int position = 1;
        for (long stopId : route.stopIds()) {
            jdbc.sql("INSERT INTO route_stops (route_id, position, stop_id) VALUES (:id, :position, :stopId)")
                    .param("id", id)
                    .param("position", position++)
                    .param("stopId", stopId)
                    .update();
        }
        return findById(id).orElseThrow();
    }

    @Transactional(readOnly = true)
    public Optional<Route> findById(long id) {
        List<Stop> stopsInOrder = jdbc.sql("""
                        SELECT s.*
                        FROM route_stops rs JOIN stops s ON s.id = rs.stop_id
                        WHERE rs.route_id = :id
                        ORDER BY rs.position""")
                .param("id", id)
                .query(StopRepository::toStop)
                .list();
        return jdbc.sql("SELECT id, operator_id, mode FROM routes WHERE id = :id")
                .param("id", id)
                .query((row, n) -> new Route(
                        row.getLong("id"),
                        row.getLong("operator_id"),
                        TransportMode.valueOf(row.getString("mode")),
                        stopsInOrder))
                .optional();
    }

    private void validate(NewRoute route) {
        List<String> problems = new ArrayList<>();
        checkOperatorAndMode(route, problems);
        checkStops(route.stopIds() == null ? List.of() : route.stopIds(), problems);
        ValidationException.throwIfAny(problems);
    }

    private void checkOperatorAndMode(NewRoute route, List<String> problems) {
        Optional<Operator> operator = operators.findById(route.operatorId());
        if (operator.isEmpty()) {
            problems.add("Operator " + route.operatorId() + " doesn't exist");
        }
        if (route.mode() == null) {
            problems.add("A route needs a transport mode");
        } else if (operator.isPresent() && !operator.get().modes().contains(route.mode())) {
            problems.add(operator.get().name() + " doesn't run " + route.mode() + ". Its modes: "
                    + new TreeSet<>(operator.get().modes()));
        }
    }

    private void checkStops(List<Long> stopIds, List<String> problems) {
        if (stopIds.size() < 2) {
            problems.add("A route needs at least two stops, but has " + stopIds.size());
        }
        if (stopIds.stream().anyMatch(Objects::isNull)) {
            problems.add("A route's stops can't include an empty one");
        }
        for (int i = 1; i < stopIds.size(); i++) {
            Long stopId = stopIds.get(i);
            if (stopId != null && stopId.equals(stopIds.get(i - 1))) {
                problems.add("Stop " + stopId + " is at positions " + i + " and " + (i + 1)
                        + ". A route can't visit the same stop twice in a row");
            }
        }
        stopIds.stream()
                .filter(Objects::nonNull)
                .distinct()
                .filter(stopId -> stops.findById(stopId).isEmpty())
                .forEach(stopId -> problems.add("Stop " + stopId + " doesn't exist"));
    }
}
