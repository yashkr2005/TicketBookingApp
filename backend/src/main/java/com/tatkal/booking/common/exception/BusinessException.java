package com.tatkal.booking.common.exception;

/**
 * Business rule violation (duplicate email, invalid credentials, seat shortfall, ...).
 * Maps to HTTP 400.
 */
public class BusinessException extends RuntimeException {

    public BusinessException(String message) {
        super(message);
    }

    public BusinessException(String message, Throwable cause) {
        super(message, cause);
    }
}
