package com.tatkal.booking.user.service;

import com.tatkal.booking.user.dto.AuthResponseDto;
import com.tatkal.booking.user.dto.LoginRequestDto;
import com.tatkal.booking.user.dto.RegisterRequestDto;
import com.tatkal.booking.user.dto.UserResponseDto;

import com.tatkal.booking.user.entity.User;

public interface UserService {

    AuthResponseDto register(RegisterRequestDto request);

    /** Validates credentials; returns the user if valid, otherwise null. */
    User authenticate(String email, String rawPassword);

    UserResponseDto getProfile();

    String generateTokenFor(User user);
}
