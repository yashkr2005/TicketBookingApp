package com.tatkal.booking.user.entity;

/**
 * Application-level roles used for RBAC via {@code @PreAuthorize}.
 */
public enum Role {
    USER,
    ADMIN
}