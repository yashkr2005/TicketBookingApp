package com.tatkal.booking.user.dto;

public record MfaSetupResponse(String secret, String qrCodeUri) {
}