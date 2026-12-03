package com.tatkal.booking.inventory.entity;

/**
 * Quota partitions the seat inventory of a train into independent pools.
 * GENERAL is booked synchronously (optimistic locking); TATKAL is booked
 * asynchronously through the Redis + Kafka fast/slow path.
 */
public enum QuotaType {
    GENERAL,
    TATKAL
}
