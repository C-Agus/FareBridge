package com.farebridge.network;

import static com.farebridge.network.TransportMode.BUS;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

import com.farebridge.money.Money;
import com.farebridge.validation.ValidationException;
import java.time.LocalDate;
import java.util.Currency;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/** NET-05: store operator fares and look up the one in force. */
class OperatorFareRepositoryTest extends NetworkTest {

    private static final LocalDate SEP_1 = LocalDate.of(2026, 9, 1);
    private static final LocalDate NOV_1 = LocalDate.of(2026, 11, 1);

    private long cityBus;

    @BeforeEach
    void saveOperator() {
        cityBus = operator("City Bus");
    }

    /** NET-05, criterion 1 (15 Oct), and the days around each change. */
    @ParameterizedTest
    @CsvSource({
        "2026-09-01, 150",
        "2026-10-15, 150",
        "2026-10-31, 150",
        "2026-11-01, 175",
        "2027-06-01, 175"
    })
    void returnsTheFareInForceOnTheDate(LocalDate date, long cents) {
        // Saved newest first, so the lookup can't be relying on the order of the rows.
        saveFare(cityBus, NOV_1, 175);
        saveFare(cityBus, SEP_1, 150);

        assertThat(fares.findInForce(cityBus, date)).map(OperatorFare::amount).contains(Money.usd(cents));
    }

    /** NET-05: no fare is not the same as a fare of zero. */
    @Test
    void thereIsNoFareBeforeTheFirstOne() {
        assertThat(fares.findInForce(cityBus, SEP_1)).isEmpty();

        saveFare(cityBus, SEP_1, 150);

        assertThat(fares.findInForce(cityBus, SEP_1.minusDays(1))).isEmpty();
    }

    /** NET-05: a caller's mistake must not look like "no fare yet". */
    @Test
    void theLookupNeedsADate() {
        assertThatNullPointerException().isThrownBy(() -> fares.findInForce(cityBus, null));
    }

    /** NET-05: a free shuttle. */
    @Test
    void aFareCanBeZero() {
        OperatorFare free = new OperatorFare(cityBus, SEP_1, Money.usd(0));

        fares.save(free);

        assertThat(fares.findInForce(cityBus, SEP_1)).contains(free);
    }

    /** NET-05: neither the lookup nor the one-fare-per-date rule mixes up operators. */
    @Test
    void eachOperatorHasItsOwnFares() {
        long vanGo = operator("Van Go");
        saveFare(cityBus, SEP_1, 200);
        saveFare(vanGo, SEP_1, 150);
        saveFare(vanGo, NOV_1, 125);

        assertThat(fares.findInForce(cityBus, NOV_1)).contains(new OperatorFare(cityBus, SEP_1, Money.usd(200)));
        assertThat(fares.findInForce(vanGo, NOV_1)).contains(new OperatorFare(vanGo, NOV_1, Money.usd(125)));
    }

    /** NET-05: effective dates may be in the past. */
    @Test
    void acceptsAPastEffectiveDate() {
        LocalDate longAgo = LocalDate.of(2001, 1, 1);

        saveFare(cityBus, longAgo, 50);

        assertThat(fares.findInForce(cityBus, SEP_1)).contains(new OperatorFare(cityBus, longAgo, Money.usd(50)));
    }

    /** NET-05, criterion 2. */
    @Test
    void rejectsANegativeFare() {
        assertRejected(
                new OperatorFare(cityBus, SEP_1, Money.usd(-1)), "A fare can't be negative, but was -1 cents");
    }

    /** NET-05: the first fare stays as it was. */
    @Test
    void rejectsASecondFareForTheSameDate() {
        saveFare(cityBus, SEP_1, 150);

        assertThatExceptionOfType(ValidationException.class)
                .isThrownBy(() -> saveFare(cityBus, SEP_1, 175))
                .satisfies(e -> assertThat(e.problems())
                        .containsExactly("Operator " + cityBus + " already has a fare that takes effect on 2026-09-01"));
        assertThat(fares.findInForce(cityBus, SEP_1)).map(OperatorFare::amount).contains(Money.usd(150));
        assertThat(rowsIn("operator_fares")).isEqualTo(1);
    }

    /** NET-05. */
    @Test
    void anUnknownOperatorCannotHaveAFareAndHasNone() {
        assertRejected(new OperatorFare(999, SEP_1, Money.usd(150)), "Operator 999 doesn't exist");
        assertThat(fares.findInForce(999, SEP_1)).isEmpty();
    }

    /** NET-05, NFR-03: only USD (assumption A3). */
    @Test
    void rejectsAnUnsupportedCurrency() {
        assertRejected(
                new OperatorFare(cityBus, SEP_1, new Money(150, Currency.getInstance("EUR"))),
                "A fare must be in USD, but was in EUR");
    }

    /** NET-05. */
    @Test
    void reportsEveryProblemAtOnce() {
        assertRejected(
                new OperatorFare(999, null, null),
                "Operator 999 doesn't exist",
                "A fare needs the date it takes effect",
                "A fare needs an amount");
    }

    private long operator(String name) {
        return operators.save(new NewOperator(name, Set.of(BUS), "info@operator.example")).id();
    }

    private void saveFare(long operatorId, LocalDate effectiveFrom, long cents) {
        fares.save(new OperatorFare(operatorId, effectiveFrom, Money.usd(cents)));
    }

    private void assertRejected(OperatorFare fare, String... problems) {
        assertThatExceptionOfType(ValidationException.class)
                .isThrownBy(() -> fares.save(fare))
                .satisfies(e -> assertThat(e.problems()).containsExactly(problems));
        assertThat(rowsIn("operator_fares")).isZero();
    }
}
