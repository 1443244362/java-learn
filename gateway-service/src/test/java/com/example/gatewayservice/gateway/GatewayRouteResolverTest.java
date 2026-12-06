package com.example.gatewayservice.gateway;

import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class GatewayRouteResolverTest {

    @Test
    void resolvesByPrefixAndKeepsBoundary() {
        GatewayRouteResolver resolver = resolver();

        assertThat(resolver.resolve("/api/orders").name()).isEqualTo("orders");
        assertThat(resolver.resolve("/api/orders/1001").name()).isEqualTo("orders");
        assertThat(resolver.resolve("/api/products/1").name()).isEqualTo("products");
    }

    @Test
    void usesLongestPrefixFirst() {
        GatewayProperties properties = new GatewayProperties();
        properties.setRoutes(Map.of(
                "api", route("/api", "http://localhost:9000"),
                "orders", route("/api/orders", "http://localhost:9001")));

        GatewayRouteResolver resolver = new GatewayRouteResolver(properties);

        assertThat(resolver.resolve("/api/orders/1").name()).isEqualTo("orders");
        assertThat(resolver.resolve("/api/users/1").name()).isEqualTo("api");
    }

    @Test
    void rejectsUnknownPath() {
        GatewayRouteResolver resolver = resolver();

        assertThatThrownBy(() -> resolver.resolve("/api/ordersx"))
                .isInstanceOf(NoRouteException.class)
                .hasMessageContaining("/api/ordersx");
    }

    @Test
    void rejectsRouteWithoutBaseUrl() {
        GatewayProperties properties = new GatewayProperties();
        GatewayProperties.Route route = new GatewayProperties.Route();
        route.setPrefix("/api/orders");
        properties.setRoutes(Map.of("orders", route));

        assertThatThrownBy(() -> new GatewayRouteResolver(properties))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("base-url");
    }

    private GatewayRouteResolver resolver() {
        GatewayProperties properties = new GatewayProperties();
        Map<String, GatewayProperties.Route> routes = new LinkedHashMap<>();
        routes.put("orders", route("/api/orders", "http://localhost:18085"));
        routes.put("products", route("/api/products", "http://localhost:8081"));
        properties.setRoutes(routes);
        return new GatewayRouteResolver(properties);
    }

    private GatewayProperties.Route route(String prefix, String baseUrl) {
        GatewayProperties.Route route = new GatewayProperties.Route();
        route.setPrefix(prefix);
        route.setBaseUrl(baseUrl);
        return route;
    }
}
