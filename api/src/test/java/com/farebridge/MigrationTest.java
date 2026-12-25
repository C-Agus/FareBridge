package com.farebridge;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;

/** FND-02: the API applies versioned migrations when it starts. Each test starts the real API. */
class MigrationTest {

    private static final String MIGRATIONS = "classpath:db/migration";
    private static final String ORDERING_EXAMPLE = "classpath:db/ordering";

    private final TestDatabase database = new TestDatabase();

    @AfterEach
    void dropDatabase() {
        database.close();
    }

    /** Criterion 1: every migration is applied, and the schema version equals the latest one. */
    @Test
    void startingOnAnEmptyDatabaseAppliesEveryMigration() throws Exception {
        List<Integer> scripts = versionsOfScriptsIn(MIGRATIONS);

        String schemaVersion = startAndStopApi();

        assertThat(scripts).isNotEmpty();
        assertThat(appliedVersions()).isEqualTo(scripts);
        assertThat(schemaVersion).isEqualTo(scripts.getLast().toString());
    }

    /** Criterion 1: "in order" means by version number. See the scripts in db/ordering. */
    @Test
    void migrationsAreAppliedInVersionOrder() throws Exception {
        String schemaVersion = startAndStopApi("--spring.flyway.locations=" + MIGRATIONS + "," + ORDERING_EXAMPLE);

        assertThat(appliedVersions()).isSorted().endsWith(999, 1000);
        assertThat(schemaVersion).isEqualTo("1000");
    }

    /** Criterion 2: a restart succeeds and leaves the migration history exactly as it was. */
    @Test
    void restartingAppliesNothingAgain() throws Exception {
        startAndStopApi();
        List<String> before = history("version || ' ' || checksum || ' ' || installed_on");

        startAndStopApi();

        assertThat(before).isNotEmpty();
        assertThat(history("version || ' ' || checksum || ' ' || installed_on")).isEqualTo(before);
    }

    /** NET-02: V8 gives the stops of an existing database the time zone that the whole town had until then. */
    @Test
    void stopsSavedBeforeTimeZonesExistedGetTheTownsTimeZone() throws Exception {
        Flyway.configure()
                .dataSource(database.url(), TestDatabase.USER, TestDatabase.PASSWORD)
                .locations(MIGRATIONS)
                .target("7")
                .load()
                .migrate();
        try (var connection = database.connect();
                var statement = connection.createStatement()) {
            statement.execute("INSERT INTO stops (name, latitude, longitude) VALUES ('Home', 30.44, -84.32)");
        }

        startAndStopApi();

        try (var connection = database.connect();
                var statement = connection.createStatement();
                ResultSet stop = statement.executeQuery("SELECT time_zone FROM stops WHERE name = 'Home'")) {
            assertThat(stop.next()).isTrue();
            assertThat(stop.getString("time_zone")).isEqualTo("America/New_York");
        }
    }

    /**
     * Starts the API with its own configuration, plus any extra arguments, and returns the schema
     * version it ended up on. Throws if the API fails to start.
     */
    private String startAndStopApi(String... extraArguments) {
        List<String> arguments = new ArrayList<>(List.of(
                "--spring.datasource.url=" + database.url(),
                "--spring.datasource.username=" + TestDatabase.USER,
                "--spring.datasource.password=" + TestDatabase.PASSWORD));
        arguments.addAll(List.of(extraArguments));
        try (ConfigurableApplicationContext api = new SpringApplicationBuilder(FareBridgeApplication.class)
                .web(WebApplicationType.NONE)
                .run(arguments.toArray(String[]::new))) {
            return api.getBean(Flyway.class).info().current().getVersion().getVersion();
        }
    }

    private List<Integer> appliedVersions() throws SQLException {
        return history("version").stream().map(Integer::valueOf).toList();
    }

    /** Reads Flyway's own history table, in the order the migrations were applied. */
    private List<String> history(String expression) throws SQLException {
        String sql = "SELECT " + expression + " FROM flyway_schema_history WHERE success ORDER BY installed_rank";
        List<String> rows = new ArrayList<>();
        try (var connection = database.connect();
                var statement = connection.createStatement();
                ResultSet result = statement.executeQuery(sql)) {
            while (result.next()) {
                rows.add(result.getString(1));
            }
        }
        return rows;
    }

    private static List<Integer> versionsOfScriptsIn(String location) throws IOException {
        return Arrays.stream(new PathMatchingResourcePatternResolver().getResources(location + "/V*.sql"))
                .map(script -> script.getFilename().replaceFirst("^V(\\d+)__.*$", "$1"))
                .map(Integer::valueOf)
                .sorted()
                .toList();
    }
}
