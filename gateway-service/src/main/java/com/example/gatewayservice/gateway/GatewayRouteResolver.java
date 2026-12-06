package com.example.gatewayservice.gateway;

import org.springframework.stereotype.Component;

import java.net.URI;
import java.util.Comparator;
import java.util.List;

/**
 * 按最长前缀匹配路由。
 *
 * <p>真实网关（Spring Cloud Gateway/Nginx/Envoy）还会支持 Path、Header、Method、
 * Query、权重、灰度等谓词；这里保留最小可用模型。</p>
 */
@Component
public class GatewayRouteResolver {

    private final List<GatewayRoute> routes;

    public GatewayRouteResolver(GatewayProperties properties) {
        this.routes = properties.getRoutes().entrySet().stream()
                .map(entry -> {
                    GatewayProperties.Route route = entry.getValue();
                    if (route.getPrefix() == null || route.getBaseUrl() == null) {
                        throw new IllegalArgumentException("路由 " + entry.getKey() + " 必须配置 prefix 和 base-url");
                    }
                    return new GatewayRoute(entry.getKey(), route.getPrefix(), URI.create(route.getBaseUrl()));
                })
                .sorted(Comparator.comparingInt((GatewayRoute route) -> route.prefix().length()).reversed())
                .toList();
    }

    public GatewayRoute resolve(String path) {
        return routes.stream()
                .filter(route -> path.equals(route.prefix()) || path.startsWith(route.prefix() + "/"))
                .findFirst()
                .orElseThrow(() -> new NoRouteException("没有匹配的路由：" + path));
    }
}
