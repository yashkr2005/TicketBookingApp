package com.tatkal.booking.inventory.dto;

import java.math.BigDecimal;
import java.time.LocalDateTime;

public record TrainResponseDto(
        Long id,
        String trainNumber,
        String name,
        String source,
        String destination,
        LocalDateTime departureTime,
        LocalDateTime arrivalTime
) {
}