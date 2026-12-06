package com.example.orderservice.discovery;

import org.junit.jupiter.api.Test;

import java.net.URI;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class LocalServiceRegistryTest {

    @Test
    void picksInstancesInRoundRobinOrder() {
        LocalServiceRegistry registry = registry(Map.of("product-service", List.of(
                "http://product-a:8081",
                "http://product-b:8081")));

        assertThat(registry.pick("product-service").uri())
                .isEqualTo(URI.create("http://product-a:8081"));
        assertThat(registry.pick("product-service").uri())
                .isEqualTo(URI.create("http://product-b:8081"));
        assertThat(registry.pick("product-service").uri())
                .isEqualTo(URI.create("http://product-a:8081"));
    }

    @Test
    void rejectsUnknownService() {
        LocalServiceRegistry registry = registry(Map.of("product-service", List.of("http://localhost:8081")));

        assertThatThrownBy(() -> registry.pick("inventory-service"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("inventory-service");
    }

    @Test
    void rejectsServiceWithoutInstances() {
        Map<String, List<String>> services = new LinkedHashMap<>();
        services.put("product-service", List.of());

        assertThatThrownBy(() -> registry(services))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("product-service");
    }

    @Test
    void keepsServiceIdOnInstance() {
        LocalServiceRegistry registry = registry(Map.of("inventory-service", List.of("http://localhost:8082")));

        ServiceInstance instance = registry.pick("inventory-service");

        assertThat(instance.serviceId()).isEqualTo("inventory-service");
        assertThat(instance.uri().getPort()).isEqualTo(8082);
    }

    private LocalServiceRegistry registry(Map<String, List<String>> services) {
        DiscoveryProperties properties = new DiscoveryProperties();
        properties.setServices(services);
        return new LocalServiceRegistry(properties);
    }
}
