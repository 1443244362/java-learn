package com.example.orderservice.discovery;

import java.net.URI;

/**
 * 一个可用的服务实例。
 *
 * <p>真实注册中心（Nacos/Eureka/Consul）的实例还会带 metadata、权重、健康状态、
 * 集群/机房等信息；教学项目先保留最小字段。</p>
 */
public record ServiceInstance(String serviceId, URI uri) {
}
