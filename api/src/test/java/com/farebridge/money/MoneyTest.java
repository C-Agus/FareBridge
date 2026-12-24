package com.farebridge.money;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import java.util.Currency;
import org.junit.jupiter.api.Test;

/** NFR-03 and PLN-05: adding money is exact, or fails. */
class MoneyTest {

    @Test
    void addsCents() {
        assertThat(Money.usd(200).plus(Money.usd(150))).isEqualTo(Money.usd(350));
    }

    @Test
    void refusesToMixCurrencies() {
        Money euros = new Money(100, Currency.getInstance("EUR"));

        assertThatIllegalArgumentException().isThrownBy(() -> Money.usd(100).plus(euros));
    }

    /** Otherwise the sum would wrap around to a negative amount. */
    @Test
    void refusesASumThatDoesNotFit() {
        assertThatExceptionOfType(ArithmeticException.class)
                .isThrownBy(() -> Money.usd(Long.MAX_VALUE).plus(Money.usd(1)));
    }
}
