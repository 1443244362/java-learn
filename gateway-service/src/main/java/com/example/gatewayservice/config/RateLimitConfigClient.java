package com.example.gatewayservice.config;

import com.example.gatewayservice.ratelimit.GatewayRateLimitFilter;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import java.util.concurrent.atomic.AtomicInteger;

/**
 * 从配置中心拉取限流阈值，定时刷新。
 *
 * <p>这是“拉模式”的配置热更新：应用不重启，下一次刷新就生效。Nacos Config 的
 * @RefreshScope 是“推 + 拉”结合的体验，但客户端仍要能处理配置中心不可用。</p>
 */
@Component
public class RateLimitConfigClient {

    private static final Logger log = LoggerFactory.getLogger(RateLimitConfigClient.class);
    private static final String APPLICATION = "gateway";
    private static final String KEY = "rate-limit.requests-per-second";

    private final GatewayRateLimitFilter filter;
    private final RestClient restClient;
    private final AtomicInteger lastApplied = new AtomicInteger(Integer.MIN_VALUE);

    public RateLimitConfigClient(
            GatewayRateLimitFilter filter,
            @Value("${app.gateway.config-service-url:http://localhost:8083}") String baseUrl) {
        this.filter = filter;
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(500);
        factory.setReadTimeout(1_000);
        this.restClient = RestClient.builder()
                .baseUrl(baseUrl)
                .requestFactory(factory)
                .build();
    }

    @EventListener(ApplicationReadyEvent.class)
    public void initialRefresh() {
        refresh();
    }

    @Scheduled(fixedDelayString = "${app.gateway.config-refresh-ms:5000}")
    public void refresh() {
        try {
            ConfigEnvelope envelope = restClient.get()
                    .uri("/api/config/{application}/{key}", APPLICATION, KEY)
                    .retrieve()
                    .body(ConfigEnvelope.class);
            if (envelope == null || !envelope.success() || envelope.data() == null) {
                return;
            }
            int value = Integer.parseInt(envelope.data().value());
            filter.setRequestsPerSecond(value);
            if (lastApplied.getAndSet(value) != value) {
                log.info("rate limit refreshed from config-service: {} req/s", value);
            }
        } catch (RestClientException ex) {
            // 配置中心不可用时保留上一个有效值，不能因为拉配置失败把网关打挂。
            log.debug("config-service unavailable, keep rate limit {}: {}", filter.requestsPerSecond(), ex.getMessage());
        } catch (NumberFormatException ex) {
            log.warn("invalid rate limit value from config-service: {}", ex.getMessage());
        }
    }

    record ConfigEnvelope(boolean success, ConfigData data) {
    }

    record ConfigData(String value) {
    }
}
