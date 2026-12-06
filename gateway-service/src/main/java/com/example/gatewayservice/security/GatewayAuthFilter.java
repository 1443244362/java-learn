package com.example.gatewayservice.security;

import com.auth0.jwt.JWT;
import com.auth0.jwt.JWTVerifier;
import com.auth0.jwt.algorithms.Algorithm;
import com.auth0.jwt.exceptions.JWTVerificationException;
import com.auth0.jwt.interfaces.DecodedJWT;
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

/**
 * 网关统一 JWT 校验。
 *
 * <p>登录接口放行，其余 /api/** 必须带 Bearer token。校验通过后把用户名放进
 * request attribute，由代理控制器写入 X-Gateway-User 传给下游。</p>
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 10)
public class GatewayAuthFilter extends OncePerRequestFilter {

    public static final String USER_ATTRIBUTE = "gatewayUser";

    private final JWTVerifier verifier;
    private final ObjectMapper objectMapper;

    public GatewayAuthFilter(@Value("${security.jwt.secret}") String secret, ObjectMapper objectMapper) {
        if (secret == null || secret.getBytes(StandardCharsets.UTF_8).length < 32) {
            throw new IllegalArgumentException("security.jwt.secret 至少需要 32 字节");
        }
        this.verifier = JWT.require(Algorithm.HMAC256(secret)).build();
        this.objectMapper = objectMapper;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        String path = request.getRequestURI();
        return !path.startsWith("/api/") || path.equals("/api/auth/login");
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String header = request.getHeader("Authorization");
        if (header == null || !header.startsWith("Bearer ")) {
            unauthorized(response, "缺少 Bearer token");
            return;
        }
        try {
            DecodedJWT jwt = verifier.verify(header.substring("Bearer ".length()).trim());
            request.setAttribute(USER_ATTRIBUTE, jwt.getSubject());
            chain.doFilter(request, response);
        } catch (JWTVerificationException ex) {
            unauthorized(response, "token 无效或已过期");
        }
    }

    private void unauthorized(HttpServletResponse response, String message) throws IOException {
        response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        objectMapper.writeValue(response.getOutputStream(), GatewayError.of("UNAUTHORIZED", message));
    }
}
