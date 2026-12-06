package com.example.orderservice.discovery;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 本地服务实例清单，仅用于没有注册中心的开发环境。
 *
 * <pre>
 * app:
 *   discovery:
 *     services:
 *       product-service:
 *         - http://localhost:8081
 * </pre>
 */
@ConfigurationProperties(prefix = "app.discovery")
public class DiscoveryProperties {

    private Map<String, List<String>> services = new LinkedHashMap<>();

    public Map<String, List<String>> getServices() {
        return services;
    }

    public void setServices(Map<String, List<String>> services) {
        this.services = services;
    }
}
