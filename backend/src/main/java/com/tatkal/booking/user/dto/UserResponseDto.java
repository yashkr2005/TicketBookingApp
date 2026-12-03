package com.tatkal.booking.user.dto;

import java.time.LocalDateTime;

public record UserResponseDto(
        Long id,
        String name,
        String email,
        String phone,
        LocalDateTime createdAt
) {
}
