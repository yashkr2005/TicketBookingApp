package com.tatkal.booking.booking.service;

import com.tatkal.booking.booking.dto.BookingRequestDto;
import com.tatkal.booking.booking.dto.BookingResponseDto;
import com.tatkal.booking.inventory.entity.QuotaType;

/**
 * Strategy Pattern (blueprint section 1): each quota type owns its own
 * booking architecture. The routing facade picks the implementation at runtime.
 */
public interface BookingStrategy {

    /** Which quota this strategy serves. */
    QuotaType quotaType();

    /**
     * Executes a booking. Implementations decide their own concurrency model
     * and HTTP semantics ({@code accepted=true} signals 202 Accepted).
     */
    BookingResponseDto book(BookingRequestDto request, Long userId);
}
