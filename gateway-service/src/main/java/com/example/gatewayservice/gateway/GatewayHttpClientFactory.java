package com.example.gatewayservice.gateway;

import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.net.URI;

/**
 * 网关到下游的 HTTP 客户端工厂，超时必须显式设置。
 */
@Component
public class GatewayHttpClientFactory {

    public RestClient create(URI baseUri) {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(1_000);
        factory.setReadTimeout(2_000);
        return RestClient.builder()
                .baseUrl(baseUri.toString())
                .requestFactory(factory)
                .build();
    }
}
