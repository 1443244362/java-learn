package com.example.orderservice.integration;

import com.example.orderservice.discovery.ServiceInstance;
import com.example.orderservice.discovery.ServiceRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

/**
 * 按服务名创建 HTTP 客户端。
 *
 * <p>每次调用都重新向注册表要一个实例，所以本地轮询配置能生效；
 * 真实生产应在客户端做连接池复用、实例缓存、健康检查和重试。</p>
 */
@Component
public class ServiceRestClientFactory {

    private static final Logger log = LoggerFactory.getLogger(ServiceRestClientFactory.class);

    private final ServiceRegistry serviceRegistry;

    public ServiceRestClientFactory(ServiceRegistry serviceRegistry) {
        this.serviceRegistry = serviceRegistry;
    }

    public RestClient create(String serviceId) {
        ServiceInstance instance = serviceRegistry.pick(serviceId);
        log.debug("resolved {} -> {}", serviceId, instance.uri());
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(1_000);
        factory.setReadTimeout(2_000);
        return RestClient.builder()
                .baseUrl(instance.uri().toString())
                .requestFactory(factory)
                .build();
    }
}
