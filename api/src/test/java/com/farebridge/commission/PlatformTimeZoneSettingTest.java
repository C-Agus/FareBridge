package com.farebridge.commission;

import static org.assertj.core.api.Assertions.assertThat;

import com.farebridge.network.NetworkTest;
import java.time.Instant;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.TestPropertySource;

/** SET-01: the platform's time zone comes from the setting. */
@TestPropertySource(properties = "PLATFORM_TIME_ZONE=America/Chicago")
class PlatformTimeZoneSettingTest extends NetworkTest {

    @Autowired
    PlatformTimeZone timeZone;

    @Test
    void theSettingReachesTheApi() {
        assertThat(timeZone.dateAt(Instant.parse("2026-11-01T04:30:00Z"))).isEqualTo("2026-10-31");
    }
}
