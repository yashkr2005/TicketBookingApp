package com.tatkal.booking.user.dto;

/**
 * Returned by register/login. The frontend stores {@code token} and sends it as
 * {@code Authorization: Bearer <token>}.
 */
public record AuthResponseDto(
        String token,
        String tokenType,
        UserResponseDto user
) {

    public static AuthResponseDto bearer(String token, UserResponseDto user) {
        return new AuthResponseDto(token, "Bearer", user);
    }
}
