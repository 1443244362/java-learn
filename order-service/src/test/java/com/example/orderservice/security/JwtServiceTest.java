package com.example.orderservice.security;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class JwtServiceTest {

    private final JwtService jwtService = new JwtService(
            "test-secret-at-least-32-bytes-long-123456", 3600);

    @Test
    void createsTokenThatCanBeParsed() {
        String token = jwtService.createToken("demo");

        assertThat(token).isNotBlank();
        assertThat(jwtService.parseSubject(token)).contains("demo");
    }

    @Test
    void rejectsTamperedToken() {
        String token = jwtService.createToken("demo");

        assertThat(jwtService.parseSubject(token + "x")).isEmpty();
    }
}
