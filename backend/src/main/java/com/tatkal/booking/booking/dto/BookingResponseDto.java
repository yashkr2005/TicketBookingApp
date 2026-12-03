package com.tatkal.booking.booking.dto;

import com.tatkal.booking.booking.entity.BookingRecord;
import com.tatkal.booking.booking.entity.BookingStatus;
import com.tatkal.booking.inventory.entity.CoachClass;
import com.tatkal.booking.inventory.entity.QuotaType;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * Booking result returned to the client and used as the Kafka message payload.
 * {@code accepted=true} means HTTP 202: the booking is queued and will be
 * confirmed asynchronously by the worker.
 */
public record BookingResponseDto(
        String pnr,
        String bookingRequestId,
        Long trainId,
        LocalDate travelDate,
        CoachClass coachClass,
        QuotaType quotaType,
        String boardingStation,
        String alightingStation,
        int seats,

        BigDecimal fare,
        BookingStatus status,
        boolean accepted,
        String message,
        LocalDateTime createdAt
) {

    public static BookingResponseDto from(BookingRecord record, boolean accepted, String message) {
        return new BookingResponseDto(
                record.getPnr(),
                record.getBookingRequestId(),
                record.getTrainId(),
                record.getTravelDate(),
                record.getCoachClass(),
                record.getQuotaType(),
                record.getBoardingStation(),
                record.getAlightingStation(),
                record.getSeats(),

                record.getFare(),
                record.getStatus(),
                accepted,
                message,
                record.getCreatedAt());
    }
}
