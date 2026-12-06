package com.example.gatewayservice.gateway;

import java.net.URI;

/**
 * 解析后的路由：服务名、路径前缀、目标地址。
 */
public record GatewayRoute(String name, String prefix, URI baseUri) {
}
