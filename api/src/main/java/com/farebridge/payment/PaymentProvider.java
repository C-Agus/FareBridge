package com.farebridge.payment;

import com.farebridge.money.Money;
import java.util.UUID;

/**
 * Takes money from riders. Only {@link MockPaymentProvider} exists, so no money ever moves (BKG-02).
 *
 * <p>Never call it inside a database transaction. The provider can't undo a charge when the transaction does, and a slow
 * provider would keep the connection busy.
 */
public interface PaymentProvider {

    /**
     * Charges at most once for each key. A repeat of a charge that was approved is approved again and takes no more money.
     *
     * @throws RuntimeException if nobody knows whether the rider was charged. {@link #close} finds out.
     */
    ChargeResult charge(UUID key, Money amount, PaymentMethod method);

    /**
     * Says whether the key was charged. If it wasn't, it never will be, also not by a request that is still on its way.
     */
    boolean close(UUID key);
}
