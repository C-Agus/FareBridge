package com.farebridge.network;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** Stores stops (NET-02). */
@Repository
public class StopRepository {

    private final JdbcClient jdbc;

    StopRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public Stop save(NewStop stop) {
        validate(stop);
        return jdbc.sql("""
                        INSERT INTO stops (name, latitude, longitude) VALUES (:name, :latitude, :longitude)
                        RETURNING id, name, latitude, longitude""")
                .param("name", stop.name())
                .param("latitude", stop.latitude())
                .param("longitude", stop.longitude())
                .query(StopRepository::toStop)
                .single();
    }

    public Optional<Stop> findById(long id) {
        return jdbc.sql("SELECT id, name, latitude, longitude FROM stops WHERE id = :id")
                .param("id", id)
                .query(StopRepository::toStop)
                .optional();
    }

    static Stop toStop(ResultSet row, int rowNumber) throws SQLException {
        return new Stop(
                row.getLong("id"), row.getString("name"), row.getDouble("latitude"), row.getDouble("longitude"));
    }

    private static void validate(NewStop stop) {
        List<String> problems = new ArrayList<>();
        if (stop.name() == null || stop.name().isBlank()) {
            problems.add("A stop needs a name");
        }
        if (!isWithin(stop.latitude(), 90)) {
            problems.add("Latitude must be between -90 and 90, but was " + stop.latitude());
        }
        if (!isWithin(stop.longitude(), 180)) {
            problems.add("Longitude must be between -180 and 180, but was " + stop.longitude());
        }
        ValidationException.throwIfAny(problems);
    }

    /** False for NaN too, because every comparison with NaN is false. */
    private static boolean isWithin(double degrees, double limit) {
        return degrees >= -limit && degrees <= limit;
    }
}
