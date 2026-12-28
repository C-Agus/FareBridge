package com.farebridge.commission;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.farebridge.network.NetworkTest;
import com.farebridge.validation.ValidationException;
import java.time.DateTimeException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;

/** SET-01: store the platform's commission rates and look up the one in force. */
class CommissionRateRepositoryTest extends NetworkTest {

    private static final LocalDate NOV_1 = LocalDate.of(2026, 11, 1);

    @Autowired
    CommissionRateRepository rates;

    /** SET-01: the initial rate of 10% comes with the database. */
    @Test
    void theInitialRateIsTenPercent() {
        assertThat(rateAt("2026-10-15T12:00:00-04:00")).isEqualTo(1000);
    }

    /**
     * SET-01, both criteria, and the moments around the change. The platform's time zone is America/New_York, the
     * default. The third row is 23:30 on 31 October in Central Time.
     */
    @ParameterizedTest
    @CsvSource({
        "2026-10-15T12:00:00-04:00, 1000",
        "2026-10-31T23:59:59-04:00, 1000",
        "2026-10-31T23:30:00-05:00, 800",
        "2026-11-01T00:00:00-04:00, 800",
        "2027-06-01T12:00:00-04:00, 800"
    })
    void aRateStartsAtMidnightInThePlatformsTimeZone(String moment, int basisPoints) {
        rates.save(new CommissionRate(NOV_1, 800));

        assertThat(rateAt(moment)).isEqualTo(basisPoints);
    }

    /** SET-01: the setting decides, not the server's own time zone. */
    @ParameterizedTest
    @CsvSource({"America/New_York, 2026-11-01", "America/Chicago, 2026-10-31", "UTC, 2026-11-01"})
    void theSettingDecidesTheDate(String zone, LocalDate date) {
        Instant moment = Instant.parse("2026-11-01T04:30:00Z");

        assertThat(new PlatformTimeZone(zone).dateAt(moment)).isEqualTo(date);
    }

    /** SET-01: a mistake in the setting is noticed when the API starts, not when a rate changes. */
    @ParameterizedTest
    @ValueSource(strings = {"America/Nowhere", ""})
    void anUnknownTimeZoneIsRefused(String zone) {
        assertThatThrownBy(() -> new PlatformTimeZone(zone)).isInstanceOf(DateTimeException.class);
    }

    /** SET-01: without a rate nobody knows what is owed, so it must never count as 0%. */
    @Test
    void aMomentBeforeTheFirstRateIsAnError() {
        assertThatIllegalStateException()
                .isThrownBy(() -> rateAt("2025-12-31T12:00:00-05:00"))
                .withMessage("There is no commission rate in force on 2025-12-31");
    }

    @Test
    void rejectsASecondRateForTheSameDate() {
        rates.save(new CommissionRate(NOV_1, 800));

        assertRejected(new CommissionRate(NOV_1, 900), "There is already a commission rate that takes effect on 2026-11-01");
        assertThat(rateAt("2026-11-01T12:00:00-05:00")).isEqualTo(800);
    }

    @ParameterizedTest
    @ValueSource(ints = {-1, 10_001})
    void rejectsARateOutsideTheFare(int basisPoints) {
        assertRejected(
                new CommissionRate(NOV_1, basisPoints),
                "A commission rate must be between 0 and 10000 hundredths of a percent, but was " + basisPoints);
        assertThatExceptionOfType(DataIntegrityViolationException.class)
                .isThrownBy(() -> jdbc.sql("INSERT INTO commission_rates VALUES ('2026-11-01', :rate)")
                        .param("rate", basisPoints)
                        .update())
                .withMessageContaining("\"commission_rates_rate_range\"");
    }

    @ParameterizedTest
    @ValueSource(ints = {0, 10_000})
    void acceptsTheLimits(int basisPoints) {
        rates.save(new CommissionRate(NOV_1, basisPoints));

        assertThat(rateAt("2026-11-01T12:00:00-05:00")).isEqualTo(basisPoints);
    }

    @Test
    void rejectsARateWithoutADate() {
        assertRejected(new CommissionRate(null, 800), "A commission rate needs the date it takes effect");
    }

    private int rateAt(String moment) {
        return rates.findInForce(OffsetDateTime.parse(moment).toInstant()).basisPoints();
    }

    private void assertRejected(CommissionRate rate, String problem) {
        assertThatExceptionOfType(ValidationException.class)
                .isThrownBy(() -> rates.save(rate))
                .satisfies(e -> assertThat(e.problems()).containsExactly(problem));
    }
}
