package com.farebridge.planning;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.farebridge.ApiTest;
import java.net.http.HttpResponse;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.test.context.TestPropertySource;

/** PLN-01: one configured time zone decides what "now", "today" and "past" mean in the town (D17). */
@TestPropertySource(properties = "farebridge.town-time-zone=Pacific/Auckland")
class TownEndpointTest extends ApiTest {

    @Test
    void returnsTheConfiguredTimeZone() {
        HttpResponse<String> response = get("/api/town");

        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(response.body()).isEqualTo("{\"timeZone\":\"Pacific/Auckland\"}");
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "America/Willowbend", "UTC+5", "+05:00"})
    void refusesToStartWithATimeZoneThatBrowsersDoNotKnow(String timeZone) {
        assertThatThrownBy(() -> new TownController(timeZone))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("farebridge.town-time-zone");
    }
}
