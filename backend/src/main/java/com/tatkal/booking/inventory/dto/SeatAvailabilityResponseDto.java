package com.tatkal.booking.inventory.dto;

import com.tatkal.booking.inventory.entity.CoachClass;
import com.tatkal.booking.inventory.entity.QuotaType;
import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * Availability of one inventory partition (train, date, coach class, quota).
 * {@code source} is REDIS for Tatkal (live counter) or DB for General.
 */
public record SeatAvailabilityResponseDto(
        Long trainId,
        LocalDate travelDate,
        CoachClass coachClass,
        QuotaType quotaType,
        int seatsAvailable,
        BigDecimal fare,
        String source
) {
}