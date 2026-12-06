package com.example.orderservice.auth;

public record LoginResponse(String token, String tokenType, long expiresInSeconds) {
}
