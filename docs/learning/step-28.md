# Step 28：Spring Cloud Gateway 实战

> 目标：用真正的 Spring Cloud Gateway 替换 step 17 的 MVC 版网关。核心差异：**WebFlux 非阻塞 + `lb://` 服务发现 + 声明式断言/过滤器**。
>
> 说明：本步需要 Nacos（step 16）与至少一个下游服务，建议在 step 27 之后学。

---

## 1. 为什么换成 SCG

step 17 的 MVC 网关是用 `RestClient` 手写转发，能讲清路由、鉴权、限流、错误语义，但有几个硬伤：

- **阻塞模型**：一个请求占一个线程，2000 并发就要 2000 线程；
- **转发要自己写**：header 复制、body 透传、超时处理全是手写；
- **没有内置服务发现**：`lb://` 要自己实现。

SCG 基于 WebFlux（Netty + Reactor），一个线程能扛大量连接，且路由能力声明式配置。

## 2. 依赖隔离（最重要的一条）

```xml
<dependency>
    <groupId>org.springframework.cloud</groupId>
    <artifactId>spring-cloud-starter-gateway</artifactId>
</dependency>
```

**绝对不能有 `spring-boot-starter-web`**。两者同时存在时，Spring Boot 会以 MVC 模式启动，Gateway 的 WebFlux 自动配置失效，典型报错：

```text
Spring MVC found on classpath, which is incompatible with Spring Cloud Gateway.
```

检查手段：

```powershell
mvn -q dependency:tree -Dincludes=org.springframework.boot:spring-boot-starter-web
```

## 3. 路由配置

```yaml
spring:
  cloud:
    gateway:
      discovery:
        locator:
          enabled: false      # 关掉「按服务名自动生成路由」，显式路由更可控
      routes:
        - id: order-service
          uri: lb://order-service
          predicates:
            - Path=/api/orders/**,/api/auth/**
        - id: product-service
          uri: lb://product-service
          predicates:
            - Path=/api/products/**
        - id: inventory-service
          uri: lb://inventory-service
          predicates:
            - Path=/api/inventory/**
```

三个关键点：

1. **`lb://`** 表示交给 LoadBalancer 从 Nacos 取实例，替代写死 `http://localhost:8081`；
2. **路由按顺序匹配**，`Path` 越具体越要放前面；
3. `Path=/api/orders/**` 不会误匹配 `/api/ordersx`，SCG 的路径模式本身就带边界语义。

## 4. 断言（Predicate）与过滤器（Filter）

| 断言 | 用途 |
|---|---|
| `Path=` | 路径匹配（最常用） |
| `Method=` | 限定 GET/POST |
| `Header=` | 按请求头路由（灰度常用） |
| `Query=` | 按参数路由 |
| `Weight=` | 按权重分流（灰度发布） |

| 过滤器 | 用途 |
|---|---|
| `StripPrefix=1` | 去掉路径前缀 |
| `RewritePath` | 正则改写路径 |
| `AddRequestHeader` | 向下游注入 header |
| `RequestRateLimiter` | 限流（配 Redis） |
| `CircuitBreaker` | 熔断（配 Resilience4j） |

示例：灰度发布

```yaml
- id: order-canary
  uri: lb://order-service
  predicates:
    - Path=/api/orders/**
    - Header=X-Gray, true
- id: order-stable
  uri: lb://order-service
  predicates:
    - Path=/api/orders/**
    - Weight=order-group, 90
- id: order-gray
  uri: lb://order-service
  predicates:
    - Path=/api/orders/**
    - Weight=order-group, 10
```

## 5. 统一鉴权：GlobalFilter

网关鉴权用 `GlobalFilter` + `Ordered`，替代 step 17 的 `GatewayAuthFilter`：

```java
@Component
public class JwtGlobalFilter implements GlobalFilter, Ordered {

    private static final List<String> WHITE_LIST = List.of("/api/auth/login");

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, GatewayFilterChain chain) {
        String path = exchange.getRequest().getURI().getPath();
        if (!path.startsWith("/api/") || WHITE_LIST.contains(path)) {
            return chain.filter(exchange);
        }

        String token = extractToken(exchange.getRequest());
        if (token == null || !jwtService.isValid(token)) {
            return reject(exchange, HttpStatus.UNAUTHORIZED, "UNAUTHORIZED");
        }

        ServerHttpRequest mutated = exchange.getRequest().mutate()
                .header("X-Gateway-User", jwtService.subject(token))
                .build();
        return chain.filter(exchange.mutate().request(mutated).build());
    }

    @Override
    public int getOrder() {
        return -100;   // 越小越先执行
    }
}
```

要点：

- **返回 `Mono<Void>`**，不要写 `.block()`——在 Netty 事件循环里阻塞会直接把网关打死；
- 鉴权失败要返回**统一 JSON**，而不是默认的空 body；
- 下游必须只允许网关访问，否则可以伪造 `X-Gateway-User` 绕过鉴权。

## 6. 限流：RedisRateLimiter（令牌桶）

step 17 的固定窗口是单机内存版，多网关实例各算各的。SCG 内置 `RequestRateLimiter`，用 Redis + Lua 做**分布式令牌桶**：

```yaml
- id: order-service
  uri: lb://order-service
  predicates:
    - Path=/api/orders/**
  filters:
    - name: RequestRateLimiter
      args:
        redis-rate-limiter.replenishRate: 20     # 每秒补充令牌
        redis-rate-limiter.burstCapacity: 40     # 桶容量（允许突发）
        redis-rate-limiter.requestedTokens: 1
        key-resolver: "#{@userKeyResolver}"
```

```java
@Bean
public KeyResolver userKeyResolver() {
    return exchange -> {
        String user = exchange.getRequest().getHeaders().getFirst("X-Gateway-User");
        return Mono.just(user != null ? user : "anonymous");
    };
}
```

`replenishRate` 是稳态速率，`burstCapacity` 是突发上限。两者相等时等于严格匀速（不允许突发）；后者大于前者才允许短时尖峰。

## 7. CORS

```yaml
spring:
  cloud:
    gateway:
      globalcors:
        cors-configurations:
          '[/api/**]':
            allowedOriginPatterns:
              - "http://localhost:5173"
            allowedMethods: [GET, POST, PUT, PATCH, DELETE, OPTIONS]
            allowedHeaders: "*"
            allowCredentials: true
            maxAge: 3600
```

**只在网关配一次**。下游再配会导致响应里出现两个 `Access-Control-Allow-Origin`，浏览器直接拒绝。`allowCredentials: true` 时不能用 `allowedOrigins: "*"`，只能用 `allowedOriginPatterns`。

## 8. 统一错误与超时

```yaml
spring:
  cloud:
    gateway:
      httpclient:
        connect-timeout: 1000
        response-timeout: 3s
```

网关超时要**大于**下游服务的读超时（比如下游 2s、网关 3s），否则网关先超时，下游还在跑，白干一次。

统一错误用 `ErrorWebExceptionHandler` 覆盖默认输出，保证格式和业务服务一致：

```json
{"success":false,"code":"DEPENDENCY_UNAVAILABLE","data":null,"message":"下游服务不可用"}
```

## 9. MVC 网关 vs SCG 对照

| 能力 | step 17（MVC） | SCG |
|---|---|---|
| 模型 | 阻塞（Tomcat） | 非阻塞（Netty） |
| 路由 | YAML + 手写解析 | 声明式 predicates |
| 服务发现 | 自写 `ServiceRegistry` | 内置 `lb://` |
| 限流 | 单机固定窗口 | Redis 令牌桶 |
| 鉴权 | `HandlerInterceptor` | `GlobalFilter` |
| 转发 | 手写 header/body 复制 | 框架处理 |
| 排障难度 | 低（代码都在眼前） | 中（要理解 Reactor） |

**迁移时的思维转变**：不要试图在 SCG 里写阻塞逻辑。任何 `block()`、`Thread.sleep`、同步 DB 查询都会破坏事件循环。

## 10. 常见坑

1. **引入 `starter-web`**：网关启动即失败，或被降级成 MVC 模式。
2. **在 filter 里 `block()`**：高并发下线程池耗尽，表现为网关整体卡死。
3. **路由顺序错误**：`/api/**` 放在前面，把具体路由全吃掉。
4. **`lb://` 找不到服务**：Nacos 未注册 / 漏 loadbalancer 依赖 / 服务名大小写不一致。
5. **下游暴露公网**：绕过网关伪造 header。
6. **网关和下游都配 CORS**：响应头重复，浏览器拒绝。
7. **网关超时小于下游**：下游还在跑，网关已返回 504。
8. **限流 key 只用 IP**：NAT 环境下整栋楼共享额度。
9. **开了 `discovery.locator.enabled`**：自动生成 `/service-id/**` 路由，绕过自定义鉴权路径规则。

## 11. 练习

1. 用 SCG 重写 step 17 的四条路由，验证 `lb://` 能正确轮询两个实例。
2. 写一个 `GlobalFilter` 给所有响应加 `X-Response-Time`，超过 1s 打 WARN 日志。
3. 用 Redis 限流器限制 `/api/orders/**` 为 5 QPS，观察 429 与 `Retry-After`。
4. 用 `Weight` 断言把 10% 流量打到新版本实例，验证灰度。
5. 对比 step 17 与 SCG 的代码行数，写一页迁移记录。

## 12. 自检

- 能解释为什么网关不能有 `starter-web`；
- 知道 `lb://` 背后是谁在工作；
- 能说出 `replenishRate` 和 `burstCapacity` 的区别；
- 知道 `GlobalFilter` 为什么不能 `block()`；
- 能解释网关超时必须大于下游超时的原因；
- 能说出 `GatewayFilter` 和 `GlobalFilter` 的适用场景。
