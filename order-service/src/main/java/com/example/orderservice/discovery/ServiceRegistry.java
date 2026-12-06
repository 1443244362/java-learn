package com.example.orderservice.discovery;

/**
 * 服务发现的最小抽象：按服务名取一个可用实例。
 *
 * <p>本地用 {@link LocalServiceRegistry} 从配置读取实例列表；生产可替换为
 * Nacos/Eureka 的 DiscoveryClient 实现，调用方不需要改。</p>
 */
public interface ServiceRegistry {

    ServiceInstance pick(String serviceId);
}
