package com.farebridge.payment;

import com.farebridge.money.Money;
import org.springframework.stereotype.Component;

/** Approves or declines as the test card says, and keeps no records. */
@Component
class MockPaymentProvider implements PaymentProvider {

    @Override
    public boolean charge(String key, Money amount, PaymentMethod method) {
        return switch (method) {
            case TEST_CARD_APPROVED -> true;
            case TEST_CARD_DECLINED -> false;
        };
    }
}
