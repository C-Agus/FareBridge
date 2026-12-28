package com.farebridge.commission;

import com.farebridge.validation.ValidationException;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** Stores the platform's commission rates and finds the one in force at a moment (SET-01). */
@Repository
public class CommissionRateRepository {

    /** 100%. The database has the same limit, in commission_rates_rate_range. */
    private static final int WHOLE_FARE = 10_000;

    private final JdbcClient jdbc;
    private final PlatformTimeZone timeZone;

    CommissionRateRepository(JdbcClient jdbc, PlatformTimeZone timeZone) {
        this.jdbc = jdbc;
        this.timeZone = timeZone;
    }

    /** Saves a new rate. It never replaces one: a second rate for the same date is rejected. */
    public void save(CommissionRate rate) {
        validate(rate);
        // The database decides whether the date is taken, so two saves at the same moment can't both succeed.
        int saved = jdbc.sql("""
                        INSERT INTO commission_rates (effective_from, rate_basis_points)
                        VALUES (:effectiveFrom, :basisPoints)
                        ON CONFLICT ON CONSTRAINT commission_rates_pkey DO NOTHING""")
                .param("effectiveFrom", rate.effectiveFrom())
                .param("basisPoints", rate.basisPoints())
                .update();
        if (saved == 0) {
            throw new ValidationException(
                    List.of("There is already a commission rate that takes effect on " + rate.effectiveFrom()));
        }
    }

    /**
     * The latest rate that has taken effect by then. The first one comes with the database (V12), so only a moment
     * before it has none. That is an error, because without a rate nobody knows what the operators are owed.
     */
    public CommissionRate findInForce(Instant moment) {
        LocalDate date = timeZone.dateAt(moment);
        return jdbc.sql("""
                        SELECT effective_from, rate_basis_points
                        FROM commission_rates
                        WHERE effective_from <= :date
                        ORDER BY effective_from DESC
                        LIMIT 1""")
                .param("date", date)
                .query((row, n) -> new CommissionRate(
                        row.getObject("effective_from", LocalDate.class), row.getInt("rate_basis_points")))
                .optional()
                .orElseThrow(() -> new IllegalStateException("There is no commission rate in force on " + date));
    }

    private static void validate(CommissionRate rate) {
        List<String> problems = new ArrayList<>();
        if (rate.effectiveFrom() == null) {
            problems.add("A commission rate needs the date it takes effect");
        }
        if (rate.basisPoints() < 0 || rate.basisPoints() > WHOLE_FARE) {
            problems.add("A commission rate must be between 0 and " + WHOLE_FARE + " hundredths of a percent, but was "
                    + rate.basisPoints());
        }
        ValidationException.throwIfAny(problems);
    }
}
