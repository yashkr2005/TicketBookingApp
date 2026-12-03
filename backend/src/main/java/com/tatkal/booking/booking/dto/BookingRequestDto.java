package com.tatkal.booking.booking.dto;

import com.tatkal.booking.inventory.entity.CoachClass;
import com.tatkal.booking.inventory.entity.QuotaType;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import java.time.LocalDate;

/**
 * Booking request. {@code boardingStation} / {@code alightingStation} model the
 * partial journey (station-level inventory): a seat is consumed only on the
 * segments between these two stops. When null, the whole train journey
 * (source -&gt; destination) is assumed, preserving legacy behaviour.
 */
public record BookingRequestDto(
        @NotNull(message = "trainId is required")
        Long trainId,

        @NotNull(message = "travelDate is required")
        LocalDate travelDate,

        @NotNull(message = "coachClass is required")
        CoachClass coachClass,

        @NotNull(message = "quotaType is required")
        QuotaType quotaType,

        @Min(value = 1, message = "at least 1 seat is required")
        @Max(value = 6, message = "a single booking is capped at 6 seats")
        int seats,

        String boardingStation,

        String alightingStation
) {
}
