# Step 17：API 网关（路由、JWT、限流、CORS）

> 目标：让 `gateway-service:8080` 成为唯一入口。外部只认识网关；订单、商品、库存服务都不直接暴露。网关负责路由、认证、限流、跨域和统一错误。

## 1. 网关到底解决什么

没有网关时，前端要记住三个地址，还要在每个服务里各写一遍 JWT 校验、CORS、限流：

```text
前端 ──> order-service:18085
     ├─> product-service:8081
     └─> inventory-service:8082
```

有了网关：

```text
前端 ──> gateway:8080 ──/api/orders/**──> order-service
                       ├─/api/products/**─> product-service
                       ├─/api/inventory/**> inventory-service
                       └─/api/auth/**─────> order-service
```

网关的职责要克制，别做成“什么都往里塞”的 ESB：

| 该做 | 不该做 |
|---|---|
| 路由、协议转换 | 业务编排、订单状态机 |
| 认证/鉴权、限流 | 每个服务的领域校验 |
| CORS、统一错误格式 | 数据库访问 |
| 灰度、重试、熔断（谨慎） | 长时间的业务事务 |

## 2. 路由表

`application.yaml`：

```yaml
app:
  gateway:
    routes:
      auth:
        prefix: /api/auth
        base-url: ${ORDER_SERVICE_URL:http://localhost:18085}
      orders:
        prefix: /api/orders
        base-url: ${ORDER_SERVICE_URL:http://localhost:18085}
      products:
        prefix: /api/products
        base-url: ${PRODUCT_SERVICE_URL:http://localhost:8081}
      inventory:
        prefix: /api/inventory
        base-url: ${INVENTORY_SERVICE_URL:http://localhost:8082}
```

`GatewayRouteResolver` 按 **前缀长度倒序** 匹配，并且要求边界：

```java
path.equals(prefix) || path.startsWith(prefix + "/")
```

所以 `/api/ordersx` 不会误匹配 `/api/orders`。这条边界测试比“能转发”更重要——路由串线会把订单请求打到商品服务。

生产里这些地址来自 Nacos/Consul/K8s Service，而不是 YAML 写死；step 16 的 `ServiceRegistry` 就是同一个抽象。

## 3. JWT 前置校验

`GatewayAuthFilter` 在网关统一校验，下游不再重复解析 token：

```text
Authorization: Bearer <jwt>
        │
        ▼
GatewayAuthFilter ── 验签/过期 ──> 401 JSON
        │ 成功
        ▼
X-Gateway-User: demo
        │
        ▼
下游服务（可选）信任网关注入的身份
```

- 放行：`/api/auth/login`、非 `/api/**`（如 actuator）。
- 校验：HS256、secret 与 order-service 相同、必须 ≥32 字节。
- 失败：401 `UNAUTHORIZED`，不把异常栈暴露给前端。
- 成功：subject 放进 request attribute，代理时加 `X-Gateway-User`。

注意：**不要同时让网关和下游各自解析一遍 token**，否则密钥、过期策略、错误格式会出现两个版本。要么网关验完下游信任 header（必须只允许内网访问下游），要么下游自己验、网关只做粗粒度拦截。教学项目选前者，并在网络层保证下游不暴露公网。

## 4. 限流：固定窗口

`GatewayRateLimitFilter` 是单机固定窗口：

```text
key = 用户名（已认证）或 X-Forwarded-For 首段/IP
window = 当前秒
count[key]++；count > N → 429 + Retry-After: 1
```

为什么先按用户、再按 IP：NAT 后面很多用户共享一个出口 IP，纯 IP 限流会误伤；未登录接口只能按 IP。

固定窗口的缺点：临界点可能放过 2N 个请求（第 1 秒末尾 N 个 + 第 2 秒开头 N 个）。生产用 Redis + 滑动窗口/令牌桶，多网关实例共享计数。这里不引入 Redis，是为了让单机也能跑；step 20 之后再接 Redis。

## 5. 代理实现

`GatewayProxyController` 处理 `@RequestMapping("/api/**")`：

1. 解析路由，拼出下游 URI（保留 path + query）；
2. 复制请求头，跳过 hop-by-hop 头和 `Host`/`Content-Length`；
3. 有用户则加 `X-Gateway-User`；
4. 用 `RestClient` 转发 method/body；
5. 复制下游状态码、响应头、字节 body。

关键点：

- **保留 4xx/5xx**：网关不能把下游 409 改成 200，否则前端无法区分“库存不足”和“成功”。
- **不缓冲大响应**：教学项目用 `byte[]` 简单；生产用流式转发，避免大文件占内存。
- **超时**：连接 1s、读 2s；没有超时的网关会被慢下游拖死。
- **错误转换**：未知路由 404 `NO_ROUTE`，下游连不上 502 `DEPENDENCY_UNAVAILABLE`，其他 500。

## 6. CORS

浏览器跨域只认网关返回的 CORS 头，所以 CORS 配在网关，不要每个下游配一遍：

```java
registry.addMapping("/api/**")
        .allowedOriginPatterns("*")
        .allowedMethods("GET", "POST", "PUT", "PATCH", "DELETE", "OPTIONS")
        .allowedHeaders("*")
        .exposedHeaders("X-Request-Id")
        .maxAge(3600);
```

生产必须把 `allowedOriginPatterns("*")` 收敛到具体域名；`allowCredentials(true)` 和 `"*"` 不能混用。

## 7. 本地验证

启动四个进程：

```powershell
# product 8081 / inventory 8082
cd product-service;   mvn spring-boot:run
cd inventory-service; mvn spring-boot:run

# order 18085
cd order-service
$env:DB_PASSWORD='123456'
.\mvnw.cmd spring-boot:run "-Dspring-boot.run.arguments=--server.port=18085"

# gateway 8080，限流调低到 5 方便验证
cd gateway-service
mvn spring-boot:run "-Dspring-boot.run.arguments=--app.gateway.rate-limit.requests-per-second=5"
```

登录、查询、创建：

```powershell
$login = curl.exe -s -X POST 'http://localhost:8080/api/auth/login' `
  -H 'Content-Type: application/json' `
  --data-binary '@login.json'
$token = ($login | ConvertFrom-Json).data.token
$h = "Authorization: Bearer $token"

curl.exe -s -H $h 'http://localhost:8080/api/orders/1001'
```

已实测：

| 场景 | 结果 |
|---|---|
| 无 token 访问 `/api/orders/1001` | 401 `UNAUTHORIZED` |
| 带 token 查询 | 200，订单 1001 |
| 未知路由 `/api/nope` | 404 `NO_ROUTE` |
| 创建 `机械键盘` 订单 | 201，`id=1032` |
| 经网关查详情 | `productResolved=true`，`productId=1` |
| 经网关预占库存 | `available=9, reserved=1` |
| 连续 6 次（限流 5/s） | 第 1 次 200，其余 429 `RATE_LIMITED` |

PowerShell 的 JSON 引号会被原生参数解析吞掉，导致服务端收到 `{username:...}` 并报 `MALFORMED_REQUEST`。用 UTF-8 文件 + `--data-binary '@file'` 最稳：

```powershell
$utf8 = New-Object System.Text.UTF8Encoding($false)
[IO.File]::WriteAllText("$env:TEMP\login.json", '{"username":"demo","password":"demo123"}', $utf8)
```

## 8. 和 Spring Cloud Gateway 的关系

生产更常用 Spring Cloud Gateway（SCG），核心模型一样：

```yaml
spring:
  cloud:
    gateway:
      routes:
        - id: orders
          uri: lb://order-service
          predicates:
            - Path=/api/orders/**
          filters:
            - StripPrefix=0
```

SCG 的优势：基于 WebFlux 的非阻塞转发、内置 `lb://` 负载均衡、GlobalFilter、限流工厂、重试/熔断集成。

本项目没直接上 SCG 的原因：Boot 4.2 / Spring 7.1 与 Spring Cloud 2025.x 的兼容矩阵还在演进，教学环境没有 Nacos/Docker；先用 Spring MVC + `RestClient` 把 **路由、鉴权、限流、错误语义** 跑通，迁移 SCG 时只换“转发实现”，业务理解不变。

## 9. 常见坑

1. **网关和下游都配 CORS**，浏览器收到重复 `Access-Control-Allow-Origin` 直接拒绝。
2. **转发时把 `Host`/`Content-Length` 原样带过去**，下游收到错误的目标地址/长度。
3. **把下游 401 改成 500**，前端无法触发重新登录。
4. **限流 key 只用 IP**，公司/网吧 NAT 下整栋楼共享一个额度。
5. **在网关做业务事务**，网关一重启，半成品订单无法恢复。
6. **只测 200**，不测 401/404/429/502；网关的错误分支才是它的价值。
7. **JWT secret 两边不一致**，网关验过、下游验不过，表现为“刚登录就 401”。
8. **下游直接暴露公网**，攻击者绕过网关伪造 `X-Gateway-User`。下游必须只允许网关网段访问。

## 10. 练习

1. 给路由加 `strip-prefix` 配置，把 `/api/orders/**` 改写成 `/orders/**`，下游同步改。
2. 用 Redis + Lua 实现滑动窗口限流，支持多网关实例。
3. 增加 `GET /api/orders/**` 的缓存头/ETag 透传。
4. 给网关加请求体大小限制，超过 1MB 返回 413。
5. 用 SCG 重写同样的路由 + JWT GlobalFilter，比较代码量。
6. 画一张“浏览器 → 网关 → 订单 → 商品/库存”的时序图，标出每个 401/404/409/429/502 的位置。

## 11. 自检

- 能解释为什么 CORS 只在网关配；
- 能说出路由边界为什么必须加 `/`；
- 知道 401 和 403 的区别；
- 能解释固定窗口的临界问题；
- 知道 `X-Gateway-User` 为什么只能信任内网；
- 能说出 SCG 与本项目 MVC 网关的相同点和差异。
