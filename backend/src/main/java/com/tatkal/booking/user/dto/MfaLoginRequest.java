package com.tatkal.booking.user.dto;

public record MfaLoginRequest(String preAuthToken, String code) {
}