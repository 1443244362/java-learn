package com.example.orderservice.integration;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

/**
 * 服务间 HTTP 客户端。
 *
 * <p>连接超时和读超时都必须显式设置：没有超时的同步调用会把调用方线程拖死。
 * 教学项目用 RestClient；生产也可以换 Feign/WebClient，但超时/重试语义要一致。</p>
 */
@Configuration
public class RestClientConfig {

    @Bean("productRestClient")
    public RestClient productRestClient(
            @Value("${clients.product.base-url:http://localhost:8081}") String baseUrl) {
        return build(baseUrl);
    }

    @Bean("inventoryRestClient")
    public RestClient inventoryRestClient(
            @Value("${clients.inventory.base-url:http://localhost:8082}") String baseUrl) {
        return build(baseUrl);
    }

    private RestClient build(String baseUrl) {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(1_000);
        factory.setReadTimeout(2_000);
        return RestClient.builder()
                .baseUrl(baseUrl)
                .requestFactory(factory)
                .build();
    }
}
