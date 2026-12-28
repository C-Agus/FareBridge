package com.farebridge.booking;

/** The database has the same list. Cancelling comes with BKG-08. */
public enum BookingStatus {
    /** The rider is being charged. Not sold yet, and deleted if the charge is declined. */
    PENDING,
    /** Paid for. */
    CONFIRMED
}
