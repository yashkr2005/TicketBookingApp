package com.tatkal.booking.booking.entity;

/**
 * Lifecycle of a ledger entry:
 * PENDING (Tatkal message queued) -> CONFIRMED / FAILED / WAITLISTED / CANCELLED.
 */
public enum BookingStatus {
    PENDING,
    CONFIRMED,
    FAILED,
    WAITLISTED,
    CANCELLED
}
