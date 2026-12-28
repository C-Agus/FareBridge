package com.farebridge.payment;

/**
 * What a rider can pay with. There are only two test cards, because nothing here is real. The app never asks for the
 * number of a card: with a real provider, its own form would, and we would get a code like these.
 */
public enum PaymentMethod {
    TEST_CARD_APPROVED,
    TEST_CARD_DECLINED
}
