package com.tatkal.booking.user.dto;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record RegisterRequestDto(
        @NotBlank(message = "name is required")
        @Size(max = 100)
        String name,

        @NotBlank(message = "email is required")
        @Email(message = "email must be valid")
        String email,

        @Size(max = 15, message = "phone must be at most 15 characters")
        String phone,

        @NotBlank(message = "password is required")
        @Size(min = 6, max = 72, message = "password must be between 6 and 72 characters")
        String password
) {
}
