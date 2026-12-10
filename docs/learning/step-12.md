# Step 12：Spring Security 与 JWT 登录

> 目标：订单接口不再“裸奔”。用户先登录换 token，后续请求带 `Authorization: Bearer <token>`；服务端无状态校验，不依赖 session。

## 1. 为什么不是“加个拦截器判断 token”

手写拦截器也能做，但会漏掉很多边界：

- 哪些路径放行、哪些要登录；
- 没带 token、token 过期、token 伪造分别返回什么；
- 密码用什么算法存、怎么比对；
- 认证失败和授权失败怎么区分；
- 跨域、CSRF、session 固定攻击怎么处理；
- 方法级权限（`@PreAuthorize`）怎么接入。

Spring Security 是一组过滤器链（Filter Chain）。请求先经过安全过滤器，再到 DispatcherServlet。我们只需要配置“规则”和“认证入口”，不用自己维护整条链。

## 2. JWT 是什么

JWT（JSON Web Token）是三段 Base64URL 字符串：

```text
header.payload.signature
```

```json
// header
{"alg":"HS256","typ":"JWT"}

// payload
{"sub":"demo","iat":1765000000,"exp":1765007200}
```

- **header**：算法；
- **payload**：声明（subject、签发时间、过期时间、角色等），**只是编码，不是加密**，不能放密码；
- **signature**：用服务端密钥对前两段签名，防止篡改。

HS256 是对称签名：签发和校验用同一个密钥。优点是简单，缺点是所有校验方都能签发；多服务场景常用 RS256/ES256，公钥验签、私钥签发。

## 3. 本项目的认证流程

```text
POST /api/auth/login
  { "username": "demo", "password": "demo123" }
        │
        ▼
AuthenticationManager
  └─ DaoAuthenticationProvider
       ├─ UserDetailsService 查用户
       └─ BCryptPasswordEncoder.matches 校验密码
        │
        ▼
JwtService.createToken(username)
        │
        ▼
200 { "token": "...", "tokenType": "Bearer", "expiresInSeconds": 7200 }

后续请求：
Authorization: Bearer <token>
        │
        ▼
JwtAuthenticationFilter 验签、取 subject
        │
        ▼
SecurityContextHolder 写入 Authentication
        │
        ▼
授权规则放行 / 拒绝
```

## 4. 依赖

```xml
<dependency>
  <groupId>org.springframework.boot</groupId>
  <artifactId>spring-boot-starter-security</artifactId>
</dependency>
<dependency>
  <groupId>com.auth0</groupId>
  <artifactId>java-jwt</artifactId>
  <version>4.5.0</version>
</dependency>
```

`java-jwt` 只负责 JWT 的签发/校验；认证流程仍由 Spring Security 管。

## 5. 签发与校验

```java
@Service
public class JwtService {

    private final Algorithm algorithm;
    private final JWTVerifier verifier;
    private final long expiresInSeconds;

    public JwtService(
            @Value("${security.jwt.secret}") String secret,
            @Value("${security.jwt.expires-in-seconds:7200}") long expiresInSeconds) {
        if (secret == null || secret.getBytes(StandardCharsets.UTF_8).length < 32) {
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
}
```

要点：

- `verify` 会校验签名和 `exp`，过期/篡改都会抛 `JWTVerificationException`；
- 解析失败返回 `Optional.empty()`，由过滤器决定“匿名继续”，最终由 EntryPoint 返回 401；
- 密钥至少 32 字节（HS256 的安全下限），从环境变量/配置中心注入，不能提交到 Git。

## 6. 过滤器：从 Header 恢复身份

```java
public class JwtAuthenticationFilter extends OncePerRequestFilter {

    private static final String BEARER_PREFIX = "Bearer ";

    @Override
    protected void doFilterInternal(HttpServletRequest request,
                                    HttpServletResponse response,
                                    FilterChain filterChain) throws ServletException, IOException {
        String header = request.getHeader("Authorization");
        if (header != null && header.startsWith(BEARER_PREFIX)
                && SecurityContextHolder.getContext().getAuthentication() == null) {
            String token = header.substring(BEARER_PREFIX.length());
            jwtService.parseSubject(token).ifPresent(username -> {
                var authentication = new UsernamePasswordAuthenticationToken(
                        username, null, List.of(new SimpleGrantedAuthority("ROLE_USER")));
                authentication.setDetails(
                        new WebAuthenticationDetailsSource().buildDetails(request));
                SecurityContextHolder.getContext().setAuthentication(authentication);
            });
        }
        filterChain.doFilter(request, response);
    }
}
```

为什么失败不直接 `response.getWriter().write(401)`：

- “没带 token”和“token 无效”都应该走同一个 `AuthenticationEntryPoint`；
- 这样 401 的 JSON 结构、编码、traceId 才一致；
- 过滤器只负责“能认证就认证”，不负责“没认证怎么响应”。

注意：这里为了教学简化，权限固定为 `ROLE_USER`。真实项目应把角色放进 token claim，或认证后查权限表；不能信任客户端传来的角色。

## 7. 安全配置

```java
@Configuration
@EnableWebSecurity
public class SecurityConfig {

    @Bean
    public SecurityFilterChain securityFilterChain(
            HttpSecurity http,
            JwtAuthenticationFilter jwtAuthenticationFilter) throws Exception {
        http
            .csrf(AbstractHttpConfigurer::disable)
            .formLogin(AbstractHttpConfigurer::disable)
            .httpBasic(AbstractHttpConfigurer::disable)
            .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
            .authorizeHttpRequests(auth -> auth
                .requestMatchers(
                    "/api/auth/**",
                    "/actuator/health",
                    "/v3/api-docs/**",
                    "/swagger-ui/**",
                    "/swagger-ui.html",
                    "/error"
                ).permitAll()
                .anyRequest().authenticated())
            .exceptionHandling(handling -> handling
                .authenticationEntryPoint((req, res, ex) ->
                    writeJson(res, 401, ErrorCode.UNAUTHORIZED, "未登录或 token 无效"))
                .accessDeniedHandler((req, res, ex) ->
                    writeJson(res, 403, ErrorCode.FORBIDDEN, "没有访问权限")))
            .addFilterBefore(jwtAuthenticationFilter, UsernamePasswordAuthenticationFilter.class);
        return http.build();
    }
}
```

逐项解释：

| 配置 | 原因 |
|---|---|
| `csrf disable` | 纯 Bearer token、无 Cookie session，不存在 CSRF 的“浏览器自动带凭证”前提 |
| `formLogin/httpBasic disable` | 不要默认登录页和 Basic 弹窗，统一 JSON |
| `STATELESS` | 服务端不存 session，方便水平扩容 |
| `permitAll` | 登录、健康检查、API 文档不需要 token |
| `anyRequest().authenticated()` | 默认拒绝，新增接口不会意外裸奔 |
| `addFilterBefore(...)` | JWT 过滤器要在用户名密码过滤器之前恢复身份 |

**顺序很重要**：如果先做 `anyRequest().authenticated()` 的授权判断，再解析 token，就会全部 401。

## 8. 401 与 403 的区别

- **401 Unauthorized**：没有身份，或身份无效（没带 token、签名错、过期）。语义其实是“未认证”。
- **403 Forbidden**：身份有效，但没有权限（例如普通用户访问管理员接口）。

本项目：

```json
// 401
{"success":false,"code":"UNAUTHORIZED","data":null,"message":"未登录或 token 无效"}

// 403
{"success":false,"code":"FORBIDDEN","data":null,"message":"没有访问权限"}
```

登录失败也返回 401，但消息是“用户名或密码错误”。不要告诉调用方“用户不存在”还是“密码错”，避免账号枚举。

## 9. 密码存储

```java
@Bean
public PasswordEncoder passwordEncoder() {
    return new BCryptPasswordEncoder();
}
```

- 不能明文、不能 MD5/SHA1；
- BCrypt 自带盐，每次编码结果不同；
- 校验用 `matches(raw, encoded)`，不要自己比较哈希；
- 真实项目用数据库用户表，`password_hash` 列，注册时编码、登录时匹配。

## 10. 本步实际验证

启动后：

```powershell
$body = '{"username":"demo","password":"demo123"}'
$login = Invoke-RestMethod -Method Post `
  -Uri http://localhost:18084/api/auth/login `
  -ContentType application/json -Body $body

$headers = @{ Authorization = "Bearer $($login.data.token)" }
Invoke-RestMethod -Uri http://localhost:18084/api/orders/1001 -Headers $headers
```

结果：

```text
login: success=true, code=OK, tokenType=Bearer, expiresInSeconds=7200
GET /api/orders/1001 带 token -> 200
GET /api/orders/1001 不带 token -> 401 UNAUTHORIZED
POST /api/auth/login 错误密码 -> 401（单测断言 code=UNAUTHORIZED）
GET /actuator/health -> UP
GET /swagger-ui.html -> 302（正常重定向）
```

## 11. 改动地图

```text
pom.xml                                      # security + java-jwt
security/JwtService.java                     # 签发/校验
security/JwtAuthenticationFilter.java        # Bearer -> SecurityContext
security/SecurityConfig.java                  # 过滤链、密码编码、401/403
auth/LoginRequest.java                       # 登录入参
auth/LoginResponse.java                      # token 响应
auth/AuthController.java                     # POST /api/auth/login
common/ErrorCode.java                        # UNAUTHORIZED / FORBIDDEN
common/GlobalExceptionHandler.java           # 登录失败 401
resources/application.yaml                   # jwt secret / 过期时间
```

## 12. 常见坑

| 坑 | 说明 |
|---|---|
| 密钥写死在代码/配置文件并提交 | 拿到仓库就能伪造任意 token |
| 密钥太短 | HS256 密钥不足 32 字节，暴力破解风险 |
| token 里放密码/身份证 | payload 只是 Base64，不是加密 |
| 不校验 `exp` | 用 `JWT.decode` 而不是 `verify`，过期 token 永久有效 |
| 过滤器里直接写 401 | 与 EntryPoint 双份逻辑，格式不一致 |
| 放行 `/api/**` 调试后忘了删 | 接口裸奔 |
| CSRF 开着 + 无 session | POST 全部 403，误以为是权限问题 |
| 401/403 混用 | 前端无法判断该重新登录还是提示无权限 |
| 权限硬编码 `ROLE_USER` | 真实角色体系失效 |
| 登录接口无限流 | 可被撞库/暴力破解 |

## 13. 动手练习（约 30 分钟）

1. 给 `LoginResponse` 加 `role` 字段，并在 JWT 里加自定义 claim `role`，过滤器从 claim 恢复权限。
2. 把过期时间改成 10 秒，验证过期后返回 401，观察前端应如何刷新 token。
3. 新增一个 `GET /api/admin/ping`，要求 `ROLE_ADMIN`，验证普通用户是 403 而不是 401。
4. 用 `openssl rand -base64 32` 生成密钥，通过 `JWT_SECRET` 环境变量注入，确认配置文件里没有真实密钥。

## 14. 自检清单

- [ ] 能画出“登录 → 签发 → 带 token → 验签 → 授权”的完整链路。
- [ ] 知道 JWT 三段分别是什么，payload 为什么不能放敏感信息。
- [ ] 能解释 HS256 与 RS256 的取舍。
- [ ] 知道 401 和 403 的语义区别。
- [ ] 能解释为什么用 BCrypt，而不是 MD5。
- [ ] 知道 `SecurityFilterChain` 的匹配顺序和 `addFilterBefore` 的作用。
- [ ] 知道生产环境密钥应该放哪里、如何轮换。
