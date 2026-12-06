package com.example.orderservice.security;

import com.auth0.jwt.JWT;
import com.auth0.jwt.JWTVerifier;
import com.auth0.jwt.algorithms.Algorithm;
import com.auth0.jwt.exceptions.JWTVerificationException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.Optional;

/**
 * 签发和校验 JWT。
 *
 * <p>这里用 HS256：服务端持有一个密钥，签发和校验都用它。
 * 生产环境应把密钥放到配置中心/KMS，并定期轮换；不能写进代码仓库。</p>
 */
@Service
public class JwtService {

    private final Algorithm algorithm;
    private final JWTVerifier verifier;
    private final long expiresInSeconds;

    public JwtService(
            @Value("${security.jwt.secret}") String secret,
            @Value("${security.jwt.expires-in-seconds:7200}") long expiresInSeconds) {
        if (secret == null || secret.getBytes(java.nio.charset.StandardCharsets.UTF_8).length < 32) {
            throw new IllegalArgumentException("security.jwt.secret 至少需要 32 字节");
        }
        this.algorithm = Algorithm.HMAC256(secret);
        this.verifier = JWT.require(algorithm).build();
        this.expiresInSeconds = expiresInSeconds;
    }

    public String createToken(String username) {
        Instant now = Instant.now();
        return JWT.create()
                .withSubject(username)
                .withIssuedAt(now)
                .withExpiresAt(now.plusSeconds(expiresInSeconds))
                .sign(algorithm);
    }

    public Optional<String> parseSubject(String token) {
        try {
            return Optional.ofNullable(verifier.verify(token).getSubject());
        } catch (JWTVerificationException ex) {
            return Optional.empty();
        }
    }

    public long expiresInSeconds() {
        return expiresInSeconds;
    }
}
