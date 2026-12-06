package com.example.gatewayservice.gateway;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 本地可运行的网关路由表。
 *
 * <pre>
 * app:
 *   gateway:
 *     routes:
 *       orders:
 *         prefix: /api/orders
 *         base-url: http://localhost:18085
 * </pre>
 */
@ConfigurationProperties(prefix = "app.gateway")
public class GatewayProperties {

    private Map<String, Route> routes = new LinkedHashMap<>();
    private RateLimit rateLimit = new RateLimit();

    public Map<String, Route> getRoutes() {
        return routes;
    }

    public void setRoutes(Map<String, Route> routes) {
        this.routes = routes;
    }

    public RateLimit getRateLimit() {
        return rateLimit;
    }

    public void setRateLimit(RateLimit rateLimit) {
        this.rateLimit = rateLimit;
    }

    public static class Route {

        private String prefix;
        private String baseUrl;

        public String getPrefix() {
            return prefix;
        }

        public void setPrefix(String prefix) {
            this.prefix = prefix;
        }

        public String getBaseUrl() {
            return baseUrl;
        }

        public void setBaseUrl(String baseUrl) {
            this.baseUrl = baseUrl;
        }
    }

    public static class RateLimit {

        private int requestsPerSecond = 20;

        public int getRequestsPerSecond() {
            return requestsPerSecond;
        }

        public void setRequestsPerSecond(int requestsPerSecond) {
            this.requestsPerSecond = requestsPerSecond;
        }
    }
}
