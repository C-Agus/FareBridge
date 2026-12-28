package com.farebridge.payment;

/** What the provider says about a charge. */
public enum ChargeResult {
    /** The rider was charged, now or in an earlier attempt with the same key. */
    APPROVED,
    /** Not charged. The same key can be tried again. */
    DECLINED,
    /** Not charged, because the key was closed first. Another try needs another key. */
    CLOSED
}
