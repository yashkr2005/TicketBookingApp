package com.tatkal.booking.common.exception;

/**
 * Thrown when an entity looked up by id / natural key does not exist. Maps to HTTP 404.
 */
public class ResourceNotFoundException extends RuntimeException {

    public ResourceNotFoundException(String message) {
        super(message);
    }

    public ResourceNotFoundException(String resource, String key, Object value) {
        super(resource + " not found: " + key + "=" + value);
    }
}
