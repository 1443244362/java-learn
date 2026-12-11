# Step 31：微服务链路追踪

> 目标：一次「网关 → 订单 → 库存」的请求，能在一个页面上看到完整调用链、每跳耗时和失败点。
>
> 说明：本步是 step 21（可观测性）在微服务场景下的展开。单体只需要 traceId，微服务还需要**跨进程传播**。

---

## 1. 微服务为什么必须要链路追踪

单机时，一个 traceId 打日志就能串起来。拆成 5 个服务后：

```text
gateway → order-service → inventory-service → MySQL
              ↓
          product-service
```

用户说「下单很慢」，你需要回答：

- 慢在网关、订单，还是库存？
- 库存这次调用耗时多少？
- 这个请求在 5 个服务的日志里分别是哪几条？

没有链路追踪，只能一个服务一个服务翻日志，靠时间戳对齐——几乎不可能。

## 2. 三个关键概念

| 概念 | 含义 |
|---|---|
| **Trace** | 一次完整请求，全局唯一 `traceId` |
| **Span** | 一次操作（一次 HTTP 调用、一次 SQL），有 `spanId` 和父 `parentSpanId` |
| **Propagation** | 把 trace 上下文通过 HTTP header 传给下游 |

传播协议常见两种：

- **B3**（Brave/Zipkin 系）：`X-B3-TraceId`、`X-B3-SpanId`
- **W3C Trace Context**（OpenTelemetry 系）：`traceparent`

两种不兼容。选一个定下来，否则链路会断。

## 3. 依赖选型

| 方案 | 侵入性 | 适用 |
|---|---|---|
| **Micrometer Tracing + Brave** | 代码零改，加依赖 | 小团队、标准 Spring 栈 |
| **Micrometer Tracing + OTel Bridge** | 代码零改 | 未来要接 OTel 生态 |
| **SkyWalking Java Agent** | 启动参数挂 agent | 国内公司主流，无需改代码 |

本步用 **Micrometer Tracing + Brave + Zipkin**，因为它纯 Spring Boot 配置，不需要额外部署 agent。

```xml
<dependency>
    <groupId>io.micrometer</groupId>
    <artifactId>micrometer-tracing-bridge-brave</artifactId>
</dependency>
<dependency>
    <groupId>io.zipkin.reporter2</groupId>
    <artifactId>zipkin-reporter-brave</artifactId>
</dependency>
```

## 4. 配置

```yaml
management:
  tracing:
    sampling:
      probability: 1.0          # 开发环境 100%，生产建议 0.05 ~ 0.1
  zipkin:
    tracing:
      endpoint: ${ZIPKIN_URL:http://localhost:9411/api/v2/spans}
```

**采样率是第一个要理解的参数**：

- `1.0` = 全采，能看全但存储和带宽成本高；
- `0.1` = 10%，生产常用；
- 采样是**按 trace 决策**的，不会出现「半条链路」——但前提是上下文传播正确。

## 5. 日志里带 traceId

```xml
<pattern>
  %d{HH:mm:ss.SSS} [%thread] %-5level [%X{traceId:-},%X{spanId:-}] %logger{36} - %msg%n
</pattern>
```

`%X{traceId}` 从 MDC 取，Micrometer Tracing 会自动塞进去。各服务日志格式统一后，用 `traceId` 一次检索就能拿到全部 5 个服务的日志。

这也是 step 09「traceId」在微服务下的自然延伸——只是值不再由你生成，而是框架生成并跨服务传递。

## 6. 跨服务传播自动完成，但有前提

Spring Cloud 会自动处理：

- **RestClient / RestTemplate**：自动注入 header；
- **OpenFeign**：自动注入 header（但如果你自己写了 `RequestInterceptor` 覆盖 header，可能覆盖掉）；
- **Gateway**：作为链路起点，生成 traceId 并透传。

常见断链原因：

| 现象 | 原因 |
|---|---|
| 下游没有 traceId | 手写 HTTP 客户端，没走框架的拦截器 |
| traceId 变了 | 中间件/网关重新生成了 traceId |
| 链路只到第一跳 | Feign 自定义拦截器覆盖了 `traceparent` |
| 异步线程里没有 traceId | 没做上下文传递（见下） |

## 7. 异步与线程池的坑

MDC 是 **ThreadLocal**，跨线程不传递：

```java
// 错误：线程池里 traceId 丢失
executor.submit(() -> log.info("下单后处理"));
```

解决：

- 用 `@Async` + `TaskDecorator` 复制 MDC；
- 虚拟线程（JDK 21）同样不自动继承，需要显式包装；
- 消息（RocketMQ）消费端需要从消息 header 里取 traceId 手动恢复 MDC。

这是「本地看着有 traceId，异步任务日志里却没有」的根本原因。

## 8. Zipkin 与 SkyWalking 选型

| 维度 | Zipkin | SkyWalking |
|---|---|---|
| 部署 | 单 jar，轻量 | 需 OAP + UI + 存储 |
| 侵入 | 加依赖 | Java agent，零代码 |
| 功能 | 链路 | 链路 + 指标 + 拓扑 + 告警 |
| 国内使用 | 少 | **多** |

实践建议：

- **学习/小项目**：Zipkin，5 分钟跑起来；
- **公司生产**：SkyWalking（或商业 APM），因为运维统一、支持 Java/Go/Node 多语言。

## 9. 从链路到排障

拿到一条 trace 后，按耗时排序看 Span：

```text
gateway           12ms
└─ order-service  380ms
   ├─ MySQL insert 8ms
   └─ inventory    350ms   ← 瓶颈
      └─ MySQL      340ms  ← 真正瓶颈
```

**从最深的叶子节点往上找**，比从入口往下猜快得多。

配合指标：`http_server_requests_seconds` 的 P99 升高 → 抓一条慢 trace → 定位到具体下游 → 看该下游的指标。

## 10. 常见坑

1. **采样率 1.0 上生产**：存储爆炸，Zipkin/ES 被打满。
2. **传播协议混用**：一半 B3 一半 W3C，链路中间断。
3. **手写 HTTP 客户端**：不注入 trace header，断链。
4. **异步线程丢 MDC**：日志里 traceId 为空。
5. **自定义 Feign 拦截器覆盖 header**：把 `traceparent` 整个替换掉。
6. **日志格式不统一**：各服务用不同 pattern，无法按 traceId 聚合。
7. **只做链路不看指标**：链路是抽样，指标才是全量。
8. **agent 方案重复埋点**：同时装了 SkyWalking agent 和 Micrometer，出现双份 Span。

## 11. 练习

1. 给 order/product/inventory/gateway 四个服务都加 Micrometer Tracing + Zipkin，跑通一条完整链路。
2. 把采样率改成 0.1，观察 Zipkin 里 trace 数量的变化，并确认链路仍完整。
3. 故意在 Feign 拦截器里覆盖 header，观察链路断开，再修好。
4. 在 `@Async` 方法里打日志，验证 traceId 丢失，用 `TaskDecorator` 修复。
5. 对比 step 09 单体 traceId 的实现，说明「自己生成」和「框架传播」的差异。

## 12. 自检

- 能解释 Trace / Span / Propagation 的关系；
- 知道 B3 和 W3C 不能混用的原因；
- 能说出采样率的取舍；
- 知道异步场景为什么丢 traceId；
- 能定位一条慢链路并指出瓶颈；
- 能说出 Zipkin 和 SkyWalking 的适用场景。
