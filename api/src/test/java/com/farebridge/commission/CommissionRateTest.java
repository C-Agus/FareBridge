package com.farebridge.commission;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.farebridge.money.Money;
import java.time.LocalDate;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/** BKG-01, with the rounding of SET-04: the platform's fee on one leg. */
class CommissionRateTest {

    @ParameterizedTest
    @CsvSource({
        "200, 1000, 20",
        "150, 1000, 15",
        "125, 1000, 13", // 12.5
        "124, 1000, 12", // 12.4
        "126, 1000, 13", // 12.6
        "4, 1000, 0", // 0.4
        "5, 1000, 1", // 0.5
        "0, 1000, 0",
        "200, 725, 15", // 14.5
        "199, 0, 0",
        "199, 10000, 199"
    })
    void roundsHalfACentUp(long fare, int basisPoints, long fee) {
        assertThat(rate(basisPoints).feeOn(Money.usd(fare))).isEqualTo(Money.usd(fee));
    }

    @Test
    void refusesWhatItCannotCalculateExactly() {
        assertThatIllegalArgumentException().isThrownBy(() -> rate(1000).feeOn(Money.usd(-1)));
        assertThatThrownBy(() -> rate(1000).feeOn(Money.usd(Long.MAX_VALUE))).isInstanceOf(ArithmeticException.class);
    }

    private static CommissionRate rate(int basisPoints) {
        return new CommissionRate(LocalDate.of(2026, 1, 1), basisPoints);
    }
}
