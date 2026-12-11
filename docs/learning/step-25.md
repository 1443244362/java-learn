# Step 25：Spring Cloud 全家桶汇总对照表

> 目标：把 step 16~19 的「本地模拟器」和 step 26~31 的「真实组件」放在一起对照，作为一页速查表。
>
> **本步是汇总，不是入口。** 每个组件的深入配置、踩坑和练习在对应实战章节：工程骨架见 step 26、OpenFeign 见 step 27、Gateway 见 step 28、Nacos Config 见 step 29、Sentinel 见 step 30、链路追踪见 step 31。建议先完成 26~31，再回看本页做对照。

## 1. 版本矩阵（先选对版本）

| 组件 | 版本 |
|---|---|
| Spring Boot | 3.3.x |
| Spring Cloud | 2023.0.x |
| Spring Cloud Alibaba | 2023.0.x（对齐上面两者） |
| Nacos | 2.x（8848 HTTP / 9848 gRPC） |
| Sentinel | 1.8.x |
| Seata | 2.x |
| RocketMQ | 5.x |

> 版本错配是最大的坑。用 SCA 的 BOM 统一管理，不要手写分散版本。

## 2. 统一依赖管理

```xml
<dependencyManagement>
  <dependencies>
    <dependency>
      <groupId>org.springframework.cloud</groupId>
      <artifactId>spring-cloud-dependencies</artifactId>
      <version>2023.0.3</version>
      <type>pom</type>
      <scope>import</scope>
    </dependency>
    <dependency>
      <groupId>com.alibaba.cloud</groupId>
      <artifactId>spring-cloud-alibaba-dependencies</artifactId>
      <version>2023.0.3.2</version>
      <type>pom</type>
      <scope>import</scope>
    </dependency>
  </dependencies>
</dependencyManagement>
```

## 3. Nacos 注册 + 配置

```xml
<dependency>
  <groupId>com.alibaba.cloud</groupId>
  <artifactId>spring-cloud-starter-alibaba-nacos-discovery</artifactId>
</dependency>
<dependency>
  <groupId>com.alibaba.cloud</groupId>
  <artifactId>spring-cloud-starter-alibaba-nacos-config</artifactId>
</dependency>
```

```yaml
spring:
  application:
    name: order-service
  cloud:
    nacos:
      discovery:
        server-addr: ${NACOS_ADDR:localhost:8848}
      config:
        server-addr: ${NACOS_ADDR:localhost:8848}
        file-extension: yaml
  config:
    import: optional:nacos:order-service.yaml
```

启动后服务自动注册到 Nacos，`order-service` 作为服务名被其他服务发现。

## 4. OpenFeign 服务间调用

```xml
<dependency>
  <groupId>org.springframework.cloud</groupId>
  <artifactId>spring-cloud-starter-openfeign</artifactId>
</dependency>
<dependency>
  <groupId>org.springframework.cloud</groupId>
  <artifactId>spring-cloud-starter-loadbalancer</artifactId>
</dependency>
```

```java
@FeignClient(name = "inventory-service")
public interface InventoryClient {
    @PostMapping("/api/inventory/{productId}/reserve")
    ApiResponse<InventoryView> reserve(@PathVariable Long productId,
                                       @RequestParam int quantity);
}
```

`name` 是 Nacos 里的服务名，Feign + LoadBalancer 自动按名寻址，替代 step 15/16 手写的 RestClient + 本地注册表。

## 5. Sentinel 熔断/限流

```xml
<dependency>
  <groupId>com.alibaba.cloud</groupId>
  <artifactId>spring-cloud-starter-alibaba-sentinel</artifactId>
</dependency>
```

```yaml
spring:
  cloud:
    sentinel:
      transport:
        dashboard: ${SENTINEL_DASHBOARD:localhost:8080}
```

给远程调用加 `@SentinelResource(fallback = ...)`，或对 `@FeignClient` 配 `fallback` 类；限流规则可在 Sentinel 控制台动态下发。替代 step 19 的 Resilience4j。

## 6. Spring Cloud Gateway

```xml
<dependency>
  <groupId>org.springframework.cloud</groupId>
  <artifactId>spring-cloud-starter-gateway</artifactId>
</dependency>
```

```yaml
spring:
  cloud:
    gateway:
      routes:
        - id: orders
          uri: lb://order-service
          predicates:
            - Path=/api/orders/**
        - id: inventory
          uri: lb://inventory-service
          predicates:
            - Path=/api/inventory/**
```

`lb://` 走 LoadBalancer 从 Nacos 选实例，替代 step 17 的 MVC 网关。JWT 校验写成 `GlobalFilter`。

## 7. 迁移对照（模拟器 → 真实组件）

| 旧（模拟器） | 新（真实） |
|---|---|
| `LocalServiceRegistry` 轮询 | Nacos `DiscoveryClient` / `lb://` |
| `RestClient` 手写 baseUrl | OpenFeign `@FeignClient` |
| MVC 网关 `RestClient` 转发 | Spring Cloud Gateway |
| 本地 config-service 轮询 | Nacos Config + `@RefreshScope` |
| Resilience4j 熔断 | Sentinel |
| 本地日志发布器 | RocketMQ（step 23） |

## 8. 常见坑

| 坑 | 说明 |
|---|---|
| 版本错配 | SCA 对 Boot 3.x 有严格对应，先定 BOM |
| Nacos 只开 8848 | 2.x 还要 9848 gRPC，否则客户端连不上 |
| Feign 忘加 loadbalancer | `lb://` 解析失败 |
| 网关和下游都验 JWT | 密钥/策略两套，要么网关验完下游信任内网 header |
| Sentinel 没配 dashboard | 规则无法动态下发 |
| 配置热更新滥用 `@RefreshScope` | 连接池重建抖动，只对安全字段用 |

## 9. 练习

1. 本地起 Nacos，把 order-service 注册上去，用 `lb://` 通过 Feign 调 inventory。
2. 在 Sentinel 控制台给 `reserve` 配 QPS 限流，观察触发与降级。
3. 用 Spring Cloud Gateway 把三个服务收口到 8080，验证路由 + JWT + 限流。
