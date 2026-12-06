package com.example.gatewayservice.gateway;

import com.example.gatewayservice.security.GatewayAuthFilter;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.client.RestClient;
import org.springframework.web.util.UriComponentsBuilder;

import java.net.URI;
import java.util.Collections;
import java.util.Enumeration;
import java.util.List;
import java.util.Set;

/**
 * 本地可运行的转发控制器：按路由表把 /api/** 转发到下游，保留方法、query、body 和状态码。
 *
 * <p>生产建议直接用 Spring Cloud Gateway 的 RouteLocator + 过滤器链，不需要自己写代理；
 * 这里是为了在没有 Gateway 依赖/没有 Nacos 的环境里把“网关职责”跑通。</p>
 */
@RestController
public class GatewayProxyController {

    private static final Set<String> HOP_BY_HOP_HEADERS = Set.of(
            "host", "content-length", "connection", "transfer-encoding",
            "upgrade", "keep-alive", "proxy-connection", "te", "trailer");

    private final GatewayRouteResolver routeResolver;
    private final GatewayHttpClientFactory clients;

    public GatewayProxyController(GatewayRouteResolver routeResolver, GatewayHttpClientFactory clients) {
        this.routeResolver = routeResolver;
        this.clients = clients;
    }

    @RequestMapping("/api/**")
    public ResponseEntity<byte[]> proxy(HttpServletRequest request,
                                        @RequestBody(required = false) byte[] body) {
        GatewayRoute route = routeResolver.resolve(request.getRequestURI());
        URI target = targetUri(route, request);
        RestClient client = clients.create(route.baseUri());

        RestClient.RequestBodySpec spec = client.method(HttpMethod.valueOf(request.getMethod()))
                .uri(target)
                .headers(headers -> copyRequestHeaders(request, headers));

        Object user = request.getAttribute(GatewayAuthFilter.USER_ATTRIBUTE);
        if (user != null) {
            spec.header("X-Gateway-User", user.toString());
        }
        if (body != null && body.length > 0) {
            spec.body(body);
        }

        return spec.exchange((clientRequest, clientResponse) -> {
            HttpHeaders responseHeaders = new HttpHeaders();
            clientResponse.getHeaders().forEach((name, values) -> {
                if (!HOP_BY_HOP_HEADERS.contains(name.toLowerCase())) {
                    responseHeaders.put(name, values);
                }
            });
            return ResponseEntity.status(clientResponse.getStatusCode())
                    .headers(responseHeaders)
                    .body(clientResponse.bodyTo(byte[].class));
        });
    }

    private URI targetUri(GatewayRoute route, HttpServletRequest request) {
        UriComponentsBuilder builder = UriComponentsBuilder.fromUri(route.baseUri())
                .path(request.getRequestURI());
        String query = request.getQueryString();
        if (query != null && !query.isBlank()) {
            builder.query(query);
        }
        return builder.build(true).toUri();
    }

    private void copyRequestHeaders(HttpServletRequest request, HttpHeaders target) {
        Enumeration<String> names = request.getHeaderNames();
        while (names.hasMoreElements()) {
            String name = names.nextElement();
            String lower = name.toLowerCase();
            if (HOP_BY_HOP_HEADERS.contains(lower) || lower.equals("x-gateway-user")) {
                continue;
            }
            List<String> values = Collections.list(request.getHeaders(name));
            target.put(name, values);
        }
    }
}
