package com.example.configservice.config;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class ConfigServiceTest {

    private final ConfigService service = new ConfigService();

    @Test
    void seedsDefaults() {
        assertThat(service.find("gateway", "rate-limit.requests-per-second")).contains("20");
        assertThat(service.find("order", "cancel-enabled")).contains("true");
    }

    @Test
    void putReturnsPreviousValue() {
        assertThat(service.put("gateway", "rate-limit.requests-per-second", "5")).isEqualTo("20");
        assertThat(service.put("gateway", "rate-limit.requests-per-second", "8")).isEqualTo("5");
        assertThat(service.find("gateway", "rate-limit.requests-per-second")).contains("8");
    }

    @Test
    void unknownApplicationAndKeyReturnEmpty() {
        assertThat(service.find("nope", "x")).isEmpty();
        assertThat(service.find("gateway", "nope")).isEmpty();
        assertThat(service.findAll("nope")).isEmpty();
    }
}
