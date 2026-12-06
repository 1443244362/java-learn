package com.example.orderservice.discovery;

import java.net.URI;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * 从配置读取实例列表的本地注册表，按服务名轮询。
 *
 * <p>它模拟的是注册中心的“发现 + 负载均衡”两个动作，不模拟注册、心跳、健康检查。
 * 因此实例下线时必须改配置并重启，这正是生产要上 Nacos 的原因。</p>
 */
public class LocalServiceRegistry implements ServiceRegistry {

    private final Map<String, List<ServiceInstance>> instances;
    private final Map<String, AtomicInteger> counters = new ConcurrentHashMap<>();

    public LocalServiceRegistry(DiscoveryProperties properties) {
        Map<String, List<ServiceInstance>> parsed = new LinkedHashMap<>();
        properties.getServices().forEach((serviceId, urls) -> {
            if (urls == null || urls.isEmpty()) {
                throw new IllegalArgumentException("服务 " + serviceId + " 至少需要一个实例地址");
            }
            List<ServiceInstance> list = urls.stream()
                    .map(url -> new ServiceInstance(serviceId, URI.create(url.trim())))
                    .toList();
            parsed.put(serviceId, list);
        });
        this.instances = Map.copyOf(parsed);
    }

    @Override
    public ServiceInstance pick(String serviceId) {
        List<ServiceInstance> list = instances.get(serviceId);
        if (list == null || list.isEmpty()) {
            throw new IllegalArgumentException("未注册服务：" + serviceId);
        }
        int index = Math.floorMod(counters.computeIfAbsent(serviceId, key -> new AtomicInteger()).getAndIncrement(),
                list.size());
        return list.get(index);
    }
}
