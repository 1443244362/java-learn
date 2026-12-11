# Step 27：OpenFeign 声明式调用与负载均衡

> 目标：把 step 15 里手写的 `RestClient` 调用换成一条接口声明，并接上 Spring Cloud LoadBalancer，让 `http://localhost:8081` 变成 `inventory-service` 这样的服务名。
>
> 说明：本步在 step 16（Nacos 注册）之后学；没有 Nacos 时，也可用 `spring.cloud.discovery.client.simple.instances` 做静态实例列表练习。

---

## 1. 手写客户端的三个负担

step 15 的写法：

```java
RestClient client = restClientFactory.forService("inventory-service");
client.post()
      .uri("/api/inventory/{id}/reserve?quantity={q}", productId, quantity)
      .retrieve()
      .body(InventoryView.class);
```

每加一个下游接口，就要重复：拼 URL、处理超时、解析错误码、写异常映射。接口一多，这层样板代码比业务还长。

Feign 把「HTTP 调用」抽象成「Java 接口方法」：

```java
@FeignClient(name = "inventory-service")
public interface InventoryClient {

    @PostMapping("/api/inventory/{productId}/reserve")
    ApiResponse<InventoryView> reserve(@PathVariable Long productId,
                                       @RequestParam int quantity);
}
```

调用方像调本地方法一样：`inventoryClient.reserve(1L, 2)`。

## 2. 依赖与开启

```xml
<dependency>
    <groupId>org.springframework.cloud</groupId>
    <artifactId>spring-cloud-starter-openfeign</artifactId>
</dependency>
<!-- 服务名寻址必需，Boot 3 不再自带 -->
<dependency>
    <groupId>org.springframework.cloud</groupId>
    <artifactId>spring-cloud-starter-loadbalancer</artifactId>
</dependency>
```

启动类：

```java
@SpringBootApplication
@EnableFeignClients(basePackages = "top.zmplay.javalearn")
public class OrderServiceApplication { }
```

**漏了 `spring-cloud-starter-loadbalancer` 是最高频错误**，表现为 `No Feign Client for loadBalancing defined` 或 `lb://` 解析失败。

## 3. 服务名寻址：`lb://` 从哪来

```yaml
spring:
  cloud:
    openfeign:
      client:
        config:
          default:
            connect-timeout: 1000
            read-timeout: 2000
```

`@FeignClient(name = "inventory-service")` 内部等价于 `url = "http://inventory-service"`，再由 LoadBalancer 从注册中心取实例列表、按策略选一个，替换成真实 `ip:port`。

| 写法 | 含义 | 用途 |
|---|---|---|
| `name = "inventory-service"` | 走服务发现 + 负载均衡 | **生产用这个** |
| `name = "x", url = "http://localhost:8082"` | 直连，不查注册中心 | 本地联调、第三方接口 |

## 4. 负载均衡策略

默认是轮询（RoundRobin）。可换成随机、或按权重：

```yaml
spring:
  cloud:
    loadbalancer:
      configurations: random
```

自定义（比如按实例 metadata 做灰度）：

```java
public class GrayLoadBalancer implements ReactorServiceInstanceLoadBalancer {

    @Override
    public Mono<Response<ServiceInstance>> choose(Request request) {
        // 从 request 里取灰度标记，优先选 metadata.gray=true 的实例
    }
}
```

Nacos 的实例权重在控制台可调（0~1），LoadBalancer 会按权重分配流量——这是**灰度发布最轻量的做法**，不用改代码。

## 5. 超时：三层要分清

| 层级 | 配置 | 作用 |
|---|---|---|
| 连接超时 | `connect-timeout` | TCP 握手 |
| 读超时 | `read-timeout` | 等响应 |
| 熔断超时 | Sentinel / TimeLimiter | 整个调用上限 |

默认 Feign 读超时可能是 60s，等于「下游挂了我要等一分钟」——必须显式改小。经验值：`connect 1s / read 2s`，且读超时要小于上游网关的超时，形成梯度。

## 6. 错误处理：ErrorDecoder

Feign 默认把非 2xx 全抛 `FeignException`，业务层拿不到状态码语义。自定义解码器把「下游 404/409」翻译成本地异常：

```java
public class OrderErrorDecoder implements ErrorDecoder {

    @Override
    public Exception decode(String methodKey, Response response) {
        return switch (response.status()) {
            case 404 -> new ProductNotResolvedException(methodKey);
            case 409 -> new StockConflictException(methodKey);
            case 400 -> new DownstreamBadRequestException(methodKey);
            default -> new RemoteServiceException(methodKey, response.status());
        };
    }
}
```

这正好接上 step 15 的错误语义表：**业务失败（404/409）和系统失败（5xx/超时）必须分开**，前者不该计入熔断。

## 7. 请求头透传：traceId 与用户身份

网关验完 JWT 注入了 `X-Gateway-User`，order 调 inventory 时要继续带过去：

```java
@Bean
public RequestInterceptor headerRelayInterceptor() {
    return template -> {
        ServletRequestAttributes attrs =
                (ServletRequestAttributes) RequestContextHolder.getRequestAttributes();
        if (attrs == null) {
            return;
        }
        String user = attrs.getRequest().getHeader("X-Gateway-User");
        String traceId = attrs.getRequest().getHeader("X-Trace-Id");
        if (user != null) {
            template.header("X-Gateway-User", user);
        }
        if (traceId != null) {
            template.header("X-Trace-Id", traceId);
        }
    };
}
```

不透传的后果：链路追踪断在第一次远程调用，排障时看不到完整路径。

## 8. 降级：fallback 与 fallbackFactory

```java
@FeignClient(name = "inventory-service", fallbackFactory = InventoryFallbackFactory.class)
public interface InventoryClient { ... }
```

```java
@Component
public class InventoryFallbackFactory implements FallbackFactory<InventoryClient> {

    @Override
    public InventoryClient create(Throwable cause) {
        return (productId, quantity) -> {
            throw new RemoteServiceException("inventory-service", cause);
        };
    }
}
```

要点：

- `fallback` 只能拿到降级结果，**拿不到异常原因**；排查问题用 `fallbackFactory`。
- 降级不能造假成功：库存预占失败返回「成功」，会直接导致超卖。
- 需要 `feign.circuitbreaker.enabled=true` 才生效（底层交给 Sentinel 或 Resilience4j）。

## 9. 重试：默认是关的，别乱开

Feign 默认 **不重试**（`Retryer.NEVER_RETRY`），这是对的。要开必须同时满足：

- 方法幂等（GET 可以，POST 创建订单不行）；
- 有幂等键（`Idempotency-Key`）；
- 只对 5xx / 超时重试，指数退避 + 抖动；
- 最大次数 ≤ 2。

顺手 `spring.cloud.openfeign.client.config.default.retryer` 加个 `Retryer.Default` 就上生产，是重复下单的经典来源。

## 10. 与 RestClient 的取舍

| 维度 | RestClient（step 15） | OpenFeign |
|---|---|---|
| 写法 | 命令式，逐次拼 | 声明式，接口即契约 |
| 服务发现 | 要自己接 | 内置 `lb://` |
| 负载均衡 | 要自己写 | 内置 |
| 超时/重试 | 自己控制 | 配置化 |
| 调试 | 直观 | 需要开 `logging.level.feign=DEBUG` |
| 性能 | 更直接 | 多一层代理 |

结论：**内部服务间调用用 Feign，网关转发、第三方 API 用 RestClient**。两者不冲突。

## 11. 常见坑

1. **忘记 loadbalancer 依赖**：服务名解析直接失败。
2. **`@FeignClient` 接口写成 `/api/inventory/{id}` 但方法参数没加 `@PathVariable`**：URL 里留下 `{id}` 字面量，下游 404。
3. **超时用默认 60s**：下游故障时线程全被占住。
4. **POST 开自动重试**：重复下单。
5. **fallback 返回 null**：调用方 NPE，且掩盖了故障。
6. **把 4xx 算作熔断失败**：一个用户输错参数把整条链路熔断。
7. **不透传 token/traceId**：下游拿不到身份，链路断开。
8. **Feign 接口放在 common 模块**：所有服务都被迫依赖所有下游的契约，耦合反向增长。

## 12. 练习

1. 用 `@FeignClient` 替换 step 15 的 `InventoryClient`，验证轮询（起两个 inventory 实例）。
2. 写 `ErrorDecoder`，把下游 409 映射成 `StockConflictException`，确认 HTTP 仍返回 409。
3. 用 `fallbackFactory` 实现降级，比较「降级返回空」和「明确报错」对业务的影响。
4. 开 `logging.level.top.zmplay.javalearn=DEBUG`，观察 Feign 实际发出的 URL。

## 13. 自检

- 能解释 `name` 和 `url` 的区别；
- 知道为什么必须加 `spring-cloud-starter-loadbalancer`；
- 能说出 Feign 默认不重试的原因；
- 知道 `fallback` 和 `fallbackFactory` 的差异；
- 能解释超时的三层结构；
- 知道业务 4xx 不该计入熔断。
