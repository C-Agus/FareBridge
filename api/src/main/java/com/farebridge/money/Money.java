package com.farebridge.money;

import java.util.Currency;
import java.util.Objects;

/**
 * An amount of money, exact to the cent (NFR-03). As JSON it is {@code {"cents":150,"currency":"USD"}}.
 *
 * <p>It can be negative, because a ledger reversal may need that. Code that stores an amount decides which
 * amounts and currencies it accepts.
 */
public record Money(long cents, Currency currency) {

    /** The only currency the platform supports (assumption A3). */
    public static final Currency USD = Currency.getInstance("USD");

    public Money {
        Objects.requireNonNull(currency, "currency");
    }

    public static Money usd(long cents) {
        return new Money(cents, USD);
    }

    /** The exact sum. Throws rather than mixing currencies or passing the largest number a long can hold. */
    public Money plus(Money other) {
        if (!currency.equals(other.currency)) {
            throw new IllegalArgumentException("Can't add " + other.currency + " to " + currency);
        }
        return new Money(Math.addExact(cents, other.cents), currency);
    }

    /** The exact difference, which can be negative. Throws like {@link #plus}. */
    public Money minus(Money other) {
        return plus(new Money(Math.negateExact(other.cents), other.currency));
    }
}
