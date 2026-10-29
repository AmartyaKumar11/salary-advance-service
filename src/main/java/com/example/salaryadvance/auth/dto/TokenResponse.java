package com.example.salaryadvance.auth.dto;

public record TokenResponse(String accessToken, String tokenType, long expiresInSeconds) {
}
