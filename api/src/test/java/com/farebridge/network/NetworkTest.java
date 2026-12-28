package com.farebridge.network;

import com.farebridge.TestDatabase;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.jdbc.autoconfigure.JdbcConnectionDetails;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.TestPropertySource;

/**
 * Runs the API against a temporary PostgreSQL database, emptied before each test, with ids starting at 1
 * again. The tests are not transactional themselves, because that would hide whether a failed save cleans
 * up after itself.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE)
@Import(NetworkTest.TemporaryDatabase.class)
// The tests themselves say when interrupted payments are finished.
@TestPropertySource(properties = "farebridge.finish-payments-cron=-")
public abstract class NetworkTest {

    protected static final String EASTERN = "America/New_York";
    protected static final String CENTRAL = "America/Chicago";

    @Autowired
    protected JdbcClient jdbc;

    @Autowired
    protected OperatorRepository operators;

    @Autowired
    protected StopRepository stops;

    @Autowired
    protected RouteRepository routes;

    @Autowired
    protected ScheduledTripRepository trips;

    @Autowired
    protected OperatorFareRepository fares;

    /** A new table that references one of these must be added to the list. */
    @BeforeEach
    void emptyTables() {
        jdbc.sql("""
                        TRUNCATE operators, operator_modes, stops, routes, route_stops, scheduled_trips, stop_times,
                            operator_fares, users, spring_session, spring_session_attributes,
                            sign_in_attempts, bookings, booking_legs, payments,
                            mock_provider_charges
                        RESTART IDENTITY""")
                .update();
        // The first rate comes with the database (V12), so it stays.
        jdbc.sql("DELETE FROM commission_rates WHERE effective_from <> '2026-01-01'").update();
    }

    protected int rowsIn(String table) {
        return jdbc.sql("SELECT count(*) FROM " + table).query(Integer.class).single();
    }

    protected long stop(String name) {
        return stop(name, EASTERN);
    }

    protected long stop(String name, String timeZone) {
        return stops.save(new NewStop(name, null, 30.44, -84.28, timeZone)).id();
    }

    /** Spring closes the database, which drops it, when the tests are over. */
    @TestConfiguration
    static class TemporaryDatabase {

        @Bean
        TestDatabase testDatabase() {
            return new TestDatabase();
        }

        @Bean
        JdbcConnectionDetails connectionDetails(TestDatabase database) {
            return new JdbcConnectionDetails() {
                @Override
                public String getJdbcUrl() {
                    return database.url();
                }

                @Override
                public String getUsername() {
                    return TestDatabase.USER;
                }

                @Override
                public String getPassword() {
                    return TestDatabase.PASSWORD;
                }
            };
        }
    }
}
