package com.farebridge.payment;

import com.farebridge.money.Money;

/** Takes money from riders. Only {@link MockPaymentProvider} exists, so no money ever moves (BKG-02). */
public interface PaymentProvider {

    /**
     * Charges once for each key: a repeat of a charge that was approved takes no more money. After a decline, the same
     * key can be tried again.
     *
     * @param key also finds the charge at the provider
     * @return false if it was declined. An exception means that nobody knows whether the rider was charged.
     */
    boolean charge(String key, Money amount, PaymentMethod method);
}
