# Step 30：Sentinel 流量治理实战

> 目标：用 Sentinel 替换 step 19 的 Resilience4j，掌握流控、熔断降级、热点参数限流、系统自适应保护，以及规则持久化到 Nacos。
>
> 说明：本步需要 Sentinel Dashboard（默认 8080，建议改到 8858 避免和业务端口冲突）。

---

## 1. 为什么国内公司更常用 Sentinel

| 维度 | Sentinel | Resilience4j |
|---|---|---|
| 生态 | 阿里系，与 SCA 深度集成 | Spring 官方推荐（欧洲更常见） |
| 规则 | 控制台动态下发 | 主要靠配置文件 + 少量动态 |
| 能力 | 流控/熔断/热点/系统保护/授权 | 熔断/限流/重试/舱壁 |
| 可视化 | 自带 Dashboard 实时监控 | 需自建 |
| 学习曲线 | 中（概念多） | 低 |

step 19 用 Resilience4j 讲清了熔断状态机和超时分层，那些**原理完全通用**。本步把「怎么配、怎么调、怎么持久化」换成 Sentinel 的实操。

## 2. 依赖与接入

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
        dashboard: ${SENTINEL_DASHBOARD:localhost:8858}
        port: 8719           # 客户端与 Dashboard 通信端口，多实例会自增
      eager: true            # 启动即注册，不等到第一次请求
```

`eager: true` 很重要：默认懒加载，服务启动后在 Dashboard 里看不到——新手最常以为「接错了」。

## 3. 四种规则

| 规则 | 解决什么 | 典型配置 |
|---|---|---|
| **流控**（Flow） | 限制 QPS / 并发线程数 | 单机 QPS ≤ 20 |
| **熔断降级**（Degrade） | 下游持续失败时快速失败 | 慢调用比例 > 50% |
| **热点参数**（ParamFlow） | 单个参数值打爆 | 同一 productId ≤ 10 QPS |
| **系统保护**（System） | 整体负载过高时自保 | Load1 > 阈值 |

### 3.1 流控的两种阈值类型

- **QPS**：按每秒请求数限流。适合对外接口。
- **线程数**：按并发占用的线程数限流。适合「下游慢导致线程堆积」的场景，比 QPS 更能防雪崩。

流控效果还有三种：快速失败、Warm Up（预热，冷启动时逐步放量）、排队等待（匀速通过）。

### 3.2 熔断降级的三种策略

| 策略 | 触发条件 | 适用 |
|---|---|---|
| 慢调用比例 | 响应时间 > RT 阈值的比例超标 | 下游变慢 |
| 异常比例 | 异常占比超标 | 下游大量报错 |
| 异常数 | 异常个数超标 | 低频接口 |

注意：Sentinel 的熔断窗口最小 1s，且**统计维度是「资源」**——资源粒度定义得对不对，直接决定熔断准不准。

## 4. `@SentinelResource`：两个 handler 别搞混

```java
@SentinelResource(
        value = "reserveStock",
        blockHandler = "reserveBlocked",     // 被限流/熔断拦下时
        fallback = "reserveFallback"         // 业务抛异常时
)
public InventoryView reserve(Long productId, int quantity) { ... }

public InventoryView reserveBlocked(Long productId, int quantity, BlockException ex) {
    throw new RateLimitedException("库存接口限流");
}

public InventoryView reserveFallback(Long productId, int quantity, Throwable ex) {
    throw new RemoteServiceException("inventory-service", ex);
}
```

| handler | 触发时机 | 参数要求 |
|---|---|---|
| `blockHandler` | 规则拦截（限流、熔断打开） | 原参数 + 最后加 `BlockException` |
| `fallback` | 业务方法抛异常 | 原参数 + 最后加 `Throwable` |

**两者都必须是 `public`、同返回类型、同参数列表**，否则静默不生效（只打一条 warn 日志）。这是 Sentinel 最高频的踩坑点。

## 5. 业务失败与系统失败要分开

承接 step 19 的结论：

| 情况 | 异常 | 是否计入熔断 |
|---|---|---|
| 库存不足（409） | `StockConflictException` | 否 |
| 商品不存在（404） | `ProductNotResolvedException` | 否 |
| 下游 5xx / 超时 | `RemoteServiceException` | 是 |
| 被规则拦截 | `BlockException` | —— |

做法：用 `@SentinelResource(exceptionsToIgnore = {StockConflictException.class})` 把业务异常排除，否则「用户买光了库存」会把库存服务熔断，热销商品直接打挂整条链路。

## 6. Feign 整合

```yaml
feign:
  sentinel:
    enabled: true
```

开启后，`@FeignClient` 的每个方法自动成为 Sentinel 资源（资源名形如 `POST:http://inventory-service/api/inventory/{id}/reserve`），可以在 Dashboard 里直接配规则，也可以配合 step 27 的 `fallbackFactory` 做降级。

## 7. 控制台操作路径

```text
1. 启动 Dashboard： java -jar sentinel-dashboard.jar --server.port=8858
2. 启动业务服务，访问一次接口（触发资源注册）
3. Dashboard -> 簇点链路 -> 找到资源 -> 流控 / 熔断 / 热点
4. 规则默认存内存，重启丢失 -> 必须做持久化（下一节）
```

## 8. 规则持久化到 Nacos（生产必做）

Dashboard 里配的规则默认只在内存，**服务重启就没了**。生产两种做法：

**方案 A：推模式（推荐）**

在 Nacos 建 dataId `sentinel-order-service-flow-rules`，内容：

```json
[
  {
    "resource": "reserveStock",
    "limitApp": "default",
    "grade": 1,
    "count": 20,
    "strategy": 0,
    "controlBehavior": 0
  }
]
```

服务端加 `NacosDataSource` 读取，或用 `sentinel-datasource-nacos` 依赖 + 配置：

```yaml
spring:
  cloud:
    sentinel:
      datasource:
        flow:
          nacos:
            server-addr: ${NACOS_ADDR:localhost:8848}
            data-id: sentinel-order-service-flow-rules
            group-id: SENTINEL_GROUP
            rule-type: flow
```

**方案 B：改造 Dashboard 写回 Nacos**（需要改 Dashboard 源码，工作量大）。

实践建议：直接用方案 A，规则由配置中心管理，Dashboard 只作为观测工具。

## 9. 监控指标

```yaml
management:
  endpoints:
    web:
      exposure:
        include: health,info,metrics,prometheus
```

关键指标：

- `sentinel_flow_block_total`：被限流次数；
- `sentinel_degrade_block_total`：被熔断次数；
- 业务侧 429 / 503 比例；
- 下游 P99。

只配规则不看指标，等于「悄悄限流，用户莫名其妙失败」。

## 10. 常见坑

1. **`blockHandler`/`fallback` 参数写错**：方法签名不匹配，静默失效。
2. **业务异常没 ignore**：用户输错参数导致熔断。
3. **资源名混乱**：`@SentinelResource` 的 value 和 Dashboard 里的名字不一致，配了不生效。
4. **规则不持久化**：重启后规则全丢，线上「限流突然消失」。
5. **`eager` 没开**：Dashboard 里看不到服务，以为没接上。
6. **熔断窗口设得太短**：1s 窗口波动大，频繁开合。
7. **QPS 阈值按单机理解错**：Sentinel 默认是**单机阈值**，集群要配集群流控（需 Token Server）。
8. **在网关层只做限流不做熔断**：限流防的是流量，熔断防的是故障，两件事。

## 11. 练习

1. 给 `reserveStock` 配 5 QPS 流控，用循环请求验证 429，并观察 `sentinel_flow_block_total`。
2. 写 `blockHandler` 和 `fallback`，分别触发限流和业务异常，确认走的是哪个方法。
3. 把 `StockConflictException` 加入 `exceptionsToIgnore`，验证库存不足不再触发熔断。
4. 配一条慢调用熔断规则（RT > 500ms），用 WireMock 模拟慢响应验证。
5. 把规则持久化到 Nacos，重启服务确认规则仍在。
6. 对比 step 19 的 Resilience4j 配置，写一页等价配置对照表。

## 12. 自检

- 能说出 Sentinel 四种规则各自解决什么问题；
- 知道 `blockHandler` 和 `fallback` 的区别；
- 能解释为什么业务 4xx 不该计入熔断；
- 知道规则为什么要持久化、怎么持久化；
- 能说出单机阈值和集群阈值的区别；
- 能定位「Dashboard 看不到服务」的三个可能原因。
