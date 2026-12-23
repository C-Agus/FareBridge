package com.farebridge.network;

import static org.assertj.core.api.Assertions.assertThat;

import com.farebridge.FareBridgeApplication;
import com.farebridge.TestDatabase;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

/** NET-06: the setting that loads the demo town. Each test starts the real API on a new database. */
@ExtendWith(OutputCaptureExtension.class)
class DemoNetworkStartupTest {

    private final TestDatabase database = new TestDatabase();

    @AfterEach
    void dropDatabase() {
        database.close();
    }

    /** NET-06: off unless something turns it on. */
    @Test
    void nothingLoadsByDefault() throws SQLException {
        startAndStopApi();

        assertThat(count("operators")).isZero();
        assertThat(count("stops")).isZero();
        assertThat(count("routes")).isZero();
    }

    /** NET-06: with the setting docker-compose.yml uses. A restart skips the load, and says so. */
    @Test
    void loadsOnceWhenTheSettingIsOn(CapturedOutput output) throws SQLException {
        startAndStopApi("--LOAD_DEMO_NETWORK=true");

        assertThat(count("operators")).isEqualTo(3);
        int trips = count("scheduled_trips");
        assertThat(trips).isPositive();
        assertThat(output).contains("Loaded the demo network").doesNotContain("Skipped the demo network");

        startAndStopApi("--LOAD_DEMO_NETWORK=true");

        assertThat(output).contains("Skipped the demo network");
        assertThat(count("operators")).isEqualTo(3);
        assertThat(count("scheduled_trips")).isEqualTo(trips);
    }

    private void startAndStopApi(String... extraArguments) {
        List<String> arguments = new ArrayList<>(List.of(
                "--spring.datasource.url=" + database.url(),
                "--spring.datasource.username=" + TestDatabase.USER,
                "--spring.datasource.password=" + TestDatabase.PASSWORD));
        arguments.addAll(List.of(extraArguments));
        new SpringApplicationBuilder(FareBridgeApplication.class)
                .web(WebApplicationType.NONE)
                .run(arguments.toArray(String[]::new))
                .close();
    }

    private int count(String table) throws SQLException {
        try (var connection = database.connect();
                var statement = connection.createStatement();
                var result = statement.executeQuery("SELECT count(*) FROM " + table)) {
            result.next();
            return result.getInt(1);
        }
    }
}
