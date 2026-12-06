package com.example.orderservice.integration;

import io.github.resilience4j.circuitbreaker.CallNotPermittedException;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ResilienceConfigTest {

    private final ResilienceConfig config = new ResilienceConfig();

    @Test
    void circuitBreakerOpensAfterMinimumFailures() {
        CircuitBreakerRegistry registry = config.circuitBreakerRegistry();
        CircuitBreaker breaker = registry.circuitBreaker("inventoryService");

        for (int i = 0; i < 3; i++) {
            try {
                breaker.executeSupplier(() -> {
                    throw new RemoteServiceException("inventory-service", 0, new RuntimeException("down"));
                });
            } catch (RemoteServiceException ignored) {
                // 前三次失败用于填满滑动窗口。
            }
        }

        assertThat(breaker.getState()).isEqualTo(CircuitBreaker.State.OPEN);
        assertThatThrownBy(() -> breaker.executeSupplier(() -> "ok"))
                .isInstanceOf(CallNotPermittedException.class);
    }

    @Test
    void timeLimiterIsThreeSeconds() {
        var registry = config.timeLimiterRegistry();
        assertThat(registry.timeLimiter("productService").getTimeLimiterConfig().getTimeoutDuration())
                .hasSeconds(3);
    }
}
