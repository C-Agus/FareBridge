package com.farebridge.network;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/** NET-04: from stored minutes to the local time at each stop. In 2027 the clocks change on 14 March and 7 November. */
class TripStartTest {

    private static final ZoneId EASTERN = ZoneId.of("America/New_York");
    private static final ZoneId CENTRAL = ZoneId.of("America/Chicago");

    /** NET-04, criterion 4. */
    @Test
    void aStopInAnotherZoneHasItsOwnLocalTime() {
        TripStart start = new TripStart(LocalDate.of(2027, 1, 4), 540, EASTERN);

        assertThat(text(start.timeAt(540, EASTERN))).isEqualTo("2027-01-04T09:00:00-05:00");
        assertThat(text(start.timeAt(570, CENTRAL))).isEqualTo("2027-01-04T08:30:00-06:00");
    }

    /** NET-04, criterion 5: four hours from 23:30 on Saturday. */
    @ParameterizedTest
    @CsvSource({
        "2027-03-13, 2027-03-14T04:30:00-04:00",
        "2027-11-06, 2027-11-07T02:30:00-05:00",
        "2027-11-13, 2027-11-14T03:30:00-05:00"
    })
    void aRideTakesTheSameTimeWhenTheClocksChange(LocalDate date, String arrival) {
        TripStart start = new TripStart(date, 1410, EASTERN);

        assertThat(text(start.timeAt(1410 + 240, EASTERN))).isEqualTo(arrival);
    }

    /** NET-04, D22: 2:30 doesn't exist when the clocks go forward, and 1:30 comes twice when they go back. */
    @ParameterizedTest
    @CsvSource({
        "2027-03-14, 150, 2027-03-14T03:30:00-04:00, 2027-03-14T03:40:00-04:00",
        "2027-11-07, 90,  2027-11-07T01:30:00-04:00, 2027-11-07T01:40:00-04:00"
    })
    void aStartInTheHourThatTheClocksSkipOrRepeatHasARule(LocalDate date, int minutes, String leaves, String tenLater) {
        TripStart start = new TripStart(date, minutes, EASTERN);

        assertThat(text(start.timeAt(minutes, EASTERN))).isEqualTo(leaves);
        assertThat(text(start.timeAt(minutes + 10, EASTERN))).isEqualTo(tenLater);
    }

    /** AssertJ compares only the moment of an OffsetDateTime, but here the local time matters too. */
    private static String text(OffsetDateTime time) {
        return DateTimeFormatter.ISO_OFFSET_DATE_TIME.format(time);
    }
}
