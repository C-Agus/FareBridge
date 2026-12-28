package com.farebridge.planning;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.LocalDate;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** BKG-01: the text that names a ride in addresses and in JSON. */
class RideIdTest {

    @Test
    void theTextNamesTheSameRide() {
        RideId ride = new RideId(12, LocalDate.of(2027, 1, 4), 1, 3);

        assertThat(ride).hasToString("12_2027-01-04_1_3");
        assertThat(RideId.valueOf(ride.toString())).isEqualTo(ride);
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "",
                "12",
                "12_2027-01-04_1",
                "12_2027-02-30_1_3",
                "12_+999999999-01-01_1_3",
                "-1_2027-01-04_1_3",
                "9999999999999999999_2027-01-04_1_3",
                "12_2027-01-04_1_9999999999",
                "12_2027-01-04_1_3 "
            })
    void refusesAnythingElse(String text) {
        assertThatThrownBy(() -> RideId.valueOf(text)).isInstanceOf(RuntimeException.class);
    }
}
