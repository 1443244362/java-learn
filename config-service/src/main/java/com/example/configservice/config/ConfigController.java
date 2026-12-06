package com.example.configservice.config;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

@RestController
@RequestMapping("/api/config")
public class ConfigController {

    private final ConfigService configService;

    public ConfigController(ConfigService configService) {
        this.configService = configService;
    }

    @GetMapping("/{application}")
    public ApiResponse<Map<String, String>> findAll(@PathVariable String application) {
        return ApiResponse.success(configService.findAll(application));
    }

    @GetMapping("/{application}/{key}")
    public ApiResponse<ConfigItem> findOne(@PathVariable String application,
                                           @PathVariable String key) {
        String value = configService.find(application, key)
                .orElseThrow(() -> new ConfigNotFoundException(application, key));
        return ApiResponse.success(new ConfigItem(application, key, value));
    }

    @PutMapping("/{application}/{key}")
    public ApiResponse<ConfigChange> update(@PathVariable String application,
                                             @PathVariable String key,
                                             @Valid @RequestBody UpdateConfigRequest request) {
        String previous = configService.put(application, key, request.value());
        return ApiResponse.success(new ConfigChange(application, key, request.value(), previous));
    }

    public record ConfigItem(String application, String key, String value) {
    }

    public record ConfigChange(String application, String key, String value, String previous) {
    }

    public record UpdateConfigRequest(@NotBlank(message = "配置值不能为空") String value) {
    }
}
