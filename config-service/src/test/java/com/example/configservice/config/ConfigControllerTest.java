package com.example.configservice.config;

import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class ConfigControllerTest {

    private final MockMvc mockMvc = MockMvcBuilders
            .standaloneSetup(new ConfigController(new ConfigService()))
            .setControllerAdvice(new ConfigExceptionHandler())
            .build();

    @Test
    void readsDefaultValue() throws Exception {
        mockMvc.perform(get("/api/config/gateway/rate-limit.requests-per-second"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("OK"))
                .andExpect(jsonPath("$.data.value").value("20"));
    }

    @Test
    void updatesValueAndReturnsPrevious() throws Exception {
        mockMvc.perform(put("/api/config/gateway/rate-limit.requests-per-second")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"value\":\"5\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.value").value("5"))
                .andExpect(jsonPath("$.data.previous").value("20"));
    }

    @Test
    void unknownKeyReturns404() throws Exception {
        mockMvc.perform(get("/api/config/gateway/nope"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("CONFIG_NOT_FOUND"));
    }

    @Test
    void blankValueReturns400() throws Exception {
        mockMvc.perform(put("/api/config/gateway/rate-limit.requests-per-second")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"value\":\" \"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
    }
}
