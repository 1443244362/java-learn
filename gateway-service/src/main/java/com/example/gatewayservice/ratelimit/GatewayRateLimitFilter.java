package com.example.gatewayservice.ratelimit;

import com.example.gatewayservice.security.GatewayAuthFilter;
import com.example.gatewayservice.web.GatewayError;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;
import tools.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * 单机固定窗口限流：每用户（未登录则按 IP）每秒最多 N 个请求。
 *
 * <p>生产多实例必须用 Redis + 原子脚本（或网关自带的 RequestRateLimiter），
 * 否则每个实例各限各的，总流量会放大 N 倍。</p>
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 20)
public class GatewayRateLimitFilter extends OncePerRequestFilter {

    private volatile int requestsPerSecond;
    private final ObjectMapper objectMapper;
    private final ConcurrentHashMap<String, Window> windows = new ConcurrentHashMap<>();

    public GatewayRateLimitFilter(@Value("${app.gateway.rate-limit.requests-per-second:20}") int requestsPerSecond,
                                  ObjectMapper objectMapper) {
        setRequestsPerSecond(requestsPerSecond);
        this.objectMapper = objectMapper;
    }

    /**
     * 配置中心热更新入口：只改变后续请求的阈值，不清空当前窗口计数。
     */
    public void setRequestsPerSecond(int requestsPerSecond) {
        if (requestsPerSecond <= 0) {
            throw new IllegalArgumentException("requests-per-second 必须大于 0");
        }
        this.requestsPerSecond = requestsPerSecond;
    }

    public int requestsPerSecond() {
        return requestsPerSecond;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return !request.getRequestURI().startsWith("/api/");
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String key = keyOf(request);
        long currentSecond = System.currentTimeMillis() / 1000;
        Window window = windows.compute(key, (ignored, old) ->
                old == null || old.second != currentSecond ? new Window(currentSecond) : old);
        if (window.count.incrementAndGet() > requestsPerSecond) {
            response.setStatus(429);
            response.setHeader("Retry-After", "1");
            response.setCharacterEncoding(StandardCharsets.UTF_8.name());
            response.setContentType(MediaType.APPLICATION_JSON_VALUE);
            objectMapper.writeValue(response.getOutputStream(),
                    GatewayError.of("RATE_LIMITED", "请求过于频繁，请稍后再试"));
            return;
        }
        chain.doFilter(request, response);
    }

    private String keyOf(HttpServletRequest request) {
        Object user = request.getAttribute(GatewayAuthFilter.USER_ATTRIBUTE);
        if (user != null) {
            return "user:" + user;
        }
        String forwarded = request.getHeader("X-Forwarded-For");
        if (forwarded != null && !forwarded.isBlank()) {
            return "ip:" + forwarded.split(",")[0].trim();
        }
        return "ip:" + request.getRemoteAddr();
    }

    private static final class Window {

        private final long second;
        private final AtomicInteger count = new AtomicInteger();

        private Window(long second) {
            this.second = second;
        }
    }
}
