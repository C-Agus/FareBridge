package com.farebridge.planning;

import static com.farebridge.network.TransportMode.BUS;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import com.farebridge.money.Money;
import com.farebridge.network.NetworkTest;
import com.farebridge.network.NewOperator;
import com.farebridge.network.OperatorFare;
import com.farebridge.network.StopSummary;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/** PLN-05: calculate the itinerary fare. The rides are made up, because transfers don't exist yet (PLN-04). */
class ItineraryPricerTest extends NetworkTest {

    private static final LocalDate TODAY = LocalDate.of(2027, 1, 4);
    private static final LocalDate TOMORROW = TODAY.plusDays(1);

    @Autowired
    ItineraryPricer pricer;

    /** PLN-05, criterion 1. */
    @Test
    void theTotalIsTheSumOfTheLegsFares() {
        long a = operator("Operator A", TODAY, 200);
        long b = operator("Operator B", TODAY, 150);

        Itinerary itinerary = pricer.price(List.of(ride(a, TODAY.atTime(9, 5)), ride(b, TODAY.atTime(9, 26))))
                .orElseThrow();

        assertThat(itinerary.legs()).extracting(Leg::fare).containsExactly(Money.usd(200), Money.usd(150));
        assertThat(itinerary.total()).isEqualTo(Money.usd(350));
    }

    /** PLN-05, criterion 2. */
    @Test
    void aFareChangeTomorrowDoesNotAffectToday() {
        long a = operator("Operator A", TODAY.minusDays(30), 200);
        fares.save(new OperatorFare(a, TOMORROW, Money.usd(250)));

        assertThat(pricer.price(List.of(ride(a, TODAY.atTime(23, 59)))).orElseThrow().total())
                .isEqualTo(Money.usd(200));
        assertThat(pricer.price(List.of(ride(a, TOMORROW.atTime(0, 0)))).orElseThrow().total())
                .isEqualTo(Money.usd(250));
    }

    /** PLN-05: each leg has its own boarding date, so one itinerary can use fares from two days. */
    @Test
    void eachLegUsesTheDateItIsBoarded() {
        long a = operator("Operator A", TODAY, 200);
        long b = operator("Operator B", TODAY, 150);
        fares.save(new OperatorFare(a, TOMORROW, Money.usd(1000)));
        fares.save(new OperatorFare(b, TOMORROW, Money.usd(175)));

        Itinerary itinerary = pricer.price(List.of(ride(a, TODAY.atTime(23, 50)), ride(b, TOMORROW.atTime(0, 10))))
                .orElseThrow();

        assertThat(itinerary.total()).isEqualTo(Money.usd(375));
    }

    /** PLN-05: one leg without a fare is enough. The other leg's fare alone would be a wrong price. */
    @Test
    void anItineraryWithAnUnpricedLegHasNoPrice() {
        long a = operator("Operator A", TODAY, 200);
        long b = operator("Operator B", TOMORROW, 150);

        assertThat(pricer.price(List.of(ride(a, TODAY.atTime(9, 5)), ride(b, TODAY.atTime(9, 26))))).isEmpty();
    }

    /** PLN-05: a fare of zero is a price, unlike a missing one. */
    @Test
    void aFreeLegAddsNothing() {
        long a = operator("Operator A", TODAY, 200);
        long free = operator("Free Shuttle", TODAY, 0);

        assertThat(pricer.price(List.of(ride(a, TODAY.atTime(9, 5)), ride(free, TODAY.atTime(9, 26))))
                        .orElseThrow()
                        .total())
                .isEqualTo(Money.usd(200));
    }

    @Test
    void thereIsNoItineraryWithoutLegs() {
        assertThatIllegalArgumentException().isThrownBy(() -> pricer.price(List.of()));
    }

    private long operator(String name, LocalDate fareFrom, long cents) {
        long id = operators.save(new NewOperator(name, Set.of(BUS), "info@operator.example")).id();
        fares.save(new OperatorFare(id, fareFrom, Money.usd(cents)));
        return id;
    }

    private static Ride ride(long operatorId, LocalDateTime departure) {
        return new Ride(
                new RideId(1, departure.toLocalDate(), 1, 2),
                new OperatorSummary(operatorId, "Any"),
                BUS,
                new StopSummary(1, "From", null, ZoneId.of(EASTERN)),
                new StopSummary(2, "To", null, ZoneId.of(EASTERN)),
                departure.atOffset(ZoneOffset.ofHours(-5)),
                departure.plusMinutes(15).atOffset(ZoneOffset.ofHours(-5)));
    }
}
