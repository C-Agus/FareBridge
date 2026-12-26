package com.farebridge.network;

import com.farebridge.validation.NameRule;
import com.farebridge.validation.ValidationException;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.regex.Pattern;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** Stores stops (NET-02). */
@Repository
public class StopRepository {

    /** The database has the same limit, in stops_name_length and stops_description_length. */
    private static final int LONGEST_TEXT = 200;

    /** The regions of the IANA names that are places. The database has the same list, in stops_time_zone_is_a_place. */
    private static final Pattern PLACE = Pattern.compile(
            "(Africa|America|Antarctica|Arctic|Asia|Atlantic|Australia|Europe|Indian|Pacific)/.+");

    private final JdbcClient jdbc;

    StopRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /** Saves the stop, unless another one has the same name and the same description, or neither has one. */
    public Stop save(NewStop stop) {
        validate(stop);
        String description = trimToNull(stop.description());
        // The database decides whether the name is taken, so two saves at the same moment can't both succeed.
        return jdbc.sql("""
                        INSERT INTO stops (name, description, latitude, longitude, time_zone)
                        VALUES (:name, :description, :latitude, :longitude, :timeZone)
                        ON CONFLICT ON CONSTRAINT stops_name_and_description_key DO NOTHING
                        RETURNING id, name, description, latitude, longitude, time_zone""")
                .param("name", stop.name())
                .param("description", description)
                .param("latitude", stop.latitude())
                .param("longitude", stop.longitude())
                .param("timeZone", stop.timeZone())
                .query(StopRepository::toStop)
                .optional()
                .orElseThrow(() -> new ValidationException(List.of(alreadyTaken(stop.name(), description))));
    }

    public Optional<Stop> findById(long id) {
        return jdbc.sql("SELECT * FROM stops WHERE id = :id")
                .param("id", id)
                .query(StopRepository::toStop)
                .optional();
    }

    /**
     * Stops whose name contains the text, ignoring case. Names that start with it come first, then
     * alphabetically.
     */
    public List<StopSummary> search(String text, int limit) {
        // Not LIKE, where a % or _ that the rider types would match anything.
        return jdbc.sql("""
                        SELECT id, name, description, time_zone
                        FROM stops
                        WHERE strpos(lower(name), lower(:text)) > 0
                        ORDER BY strpos(lower(name), lower(:text)) > 1, lower(name), name,
                            description NULLS FIRST, id
                        LIMIT :limit""")
                .param("text", text)
                .param("limit", limit)
                .query((row, n) -> new StopSummary(
                        row.getLong("id"),
                        row.getString("name"),
                        row.getString("description"),
                        ZoneId.of(row.getString("time_zone"))))
                .list();
    }

    static Stop toStop(ResultSet row, int rowNumber) throws SQLException {
        return new Stop(
                row.getLong("id"),
                row.getString("name"),
                row.getString("description"),
                row.getDouble("latitude"),
                row.getDouble("longitude"),
                ZoneId.of(row.getString("time_zone")));
    }

    private static String trimToNull(String description) {
        return description == null || description.isBlank() ? null : description.strip();
    }

    private static String alreadyTaken(String name, String description) {
        return description == null
                ? "There is already a stop named " + name + " without a description, so this one needs one"
                : "There is already a stop named " + name + " with the description " + description;
    }

    private static void validate(NewStop stop) {
        List<String> problems = new ArrayList<>();
        NameRule.check("A stop", stop.name(), problems);
        if (stop.description() != null && stop.description().indexOf('\0') >= 0) {
            problems.add("A stop's description can't contain a NUL character");
        }
        if (isTooLong(stop.name())) {
            problems.add("A stop's name can't be longer than " + LONGEST_TEXT + " characters");
        }
        if (isTooLong(trimToNull(stop.description()))) {
            problems.add("A stop's description can't be longer than " + LONGEST_TEXT + " characters");
        }
        if (!isWithin(stop.latitude(), 90)) {
            problems.add("Latitude must be between -90 and 90, but was " + stop.latitude());
        }
        if (!isWithin(stop.longitude(), 180)) {
            problems.add("Longitude must be between -180 and 180, but was " + stop.longitude());
        }
        checkTimeZone(stop.timeZone(), problems);
        ValidationException.throwIfAny(problems);
    }

    private static void checkTimeZone(String timeZone, List<String> problems) {
        if (timeZone == null || timeZone.isBlank()) {
            problems.add("A stop needs a time zone");
        } else if (!PLACE.matcher(timeZone).matches() || !ZoneId.getAvailableZoneIds().contains(timeZone)) {
            // Java also knows offsets, such as "UTC-5" and "Etc/GMT+5", which ignore daylight saving time.
            problems.add("A stop's time zone must be the name of a place, such as America/New_York, but was " + timeZone);
        }
    }

    /** Counts characters as PostgreSQL does, so an emoji is one. */
    private static boolean isTooLong(String text) {
        return text != null && text.codePointCount(0, text.length()) > LONGEST_TEXT;
    }

    /** False for NaN too, because every comparison with NaN is false. */
    private static boolean isWithin(double degrees, double limit) {
        return degrees >= -limit && degrees <= limit;
    }
}
