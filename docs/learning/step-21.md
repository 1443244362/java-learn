# Step 21：可观测性与上线

> 目标：服务上线后能回答三个问题——「服务活着吗？」「慢在哪？」「这次请求经过了哪些服务？」。分别对应指标、日志、链路。

## 1. 可观测性三支柱

| 支柱 | 回答 | 主流工具 |
|---|---|---|
| Metrics（指标） | 多少 QPS、P99 延迟、错误率 | Micrometer + Prometheus + Grafana |
| Logging（日志） | 某次请求具体发生了什么 | 结构化日志（JSON）+ traceId |
| Tracing（链路） | 一次跨服务调用经过谁、各耗时多少 | Micrometer Tracing + SkyWalking / Zipkin |

只做其一不够：指标告诉你「变慢了」，日志告诉你「报什么错」，链路告诉你「是哪个下游拖的」。

## 2. 指标：Micrometer + Prometheus

依赖：

```xml
<dependency>
  <groupId>io.micrometer</groupId>
  <artifactId>micrometer-registry-prometheus</artifactId>
</dependency>
```

配置：

```yaml
management:
  endpoints:
    web:
      exposure:
        include: health,info,prometheus
  metrics:
    tags:
      application: ${spring.application.name}
```

`/actuator/prometheus` 输出 Prometheus 文本格式，被 Prometheus 抓取。关键指标：

- `http_server_requests_seconds_count / _sum`：请求量与耗时；
- `jvm_memory_used_bytes`：堆/非堆内存；
- `hikaricp_connections_active`：连接池；
- `resilience4j_circuitbreaker_*`（step 19 后）。

## 3. 结构化日志 + traceId

生产日志用 JSON（logstash-logback-encoder），便于 ELK/Loki 检索。核心是每条日志都带 `traceId`（step 09 的 MDC）+ 应用名 + 实例。

```xml
<encoder class="net.logstash.logback.encoder.LogstashEncoder"/>
```

```yaml
logging:
  level:
    root: INFO
```

## 4. 链路追踪

Spring Boot 3 用 Micrometer Tracing：

```xml
<dependency>
  <groupId>io.micrometer</groupId>
  <artifactId>micrometer-tracing-bridge-brave</artifactId>
</dependency>
```

配合 SkyWalking（国内常用，无需改代码，通过 Java Agent 探针）或 Zipkin。接入后一次请求从网关到数据库的每一跳都有 Span，能定位「订单服务 300ms 里 280ms 卡在库存服务」。

## 5. Grafana 大盘 + 告警

- 大盘至少 4 类：请求量/成功率、延迟分位（P50/P95/P99）、JVM、下游依赖（502/503 比例）。
- 告警规则示例：熔断打开持续 1 分钟 → 告警；错误率 > 1% → 告警；P99 > 阈值 → 告警。
- 告警要「可行动」：只报「磁盘满了」不报「谁来处理」没有意义。

## 6. 健康检查与 K8s 探针

`liveness`（进程是否还活着）与 `readiness`（是否准备好接流量）要分开：

```yaml
management:
  endpoint:
    health:
      probes:
        enabled: true
      group:
        readiness:
          include: readinessState,db
```

- `livenessProbe` 失败 → 重启容器；
- `readinessProbe` 失败 → 摘除流量（依赖没就绪时不能误重启）。

## 7. 上线清单（checklist）

- [ ] 指标暴露给 Prometheus，Grafana 有基础大盘
- [ ] 日志是 JSON + traceId，能被检索
- [ ] 链路追踪跨服务打通
- [ ] 关键指标有告警，且告警能定位到人
- [ ] liveness/readiness 分离，探针指向正确端点
- [ ] 日志/指标有保留策略，磁盘不会被打满

## 8. 常见坑

| 坑 | 说明 |
|---|---|
| 只开 debug 不打指标 | 慢的时候只能靠猜 |
| 日志非结构化 | 无法按 traceId/错误码检索 |
| liveness 依赖 DB | DB 抖动导致所有实例被重启，雪崩 |
| 探针不做区分 | readiness 失败也重启，问题被掩盖 |
| 指标无标签 | 多实例/多环境混在一起，无法定位 |
| 告警阈值拍脑袋 | 要么天天误报，要么真故障不响 |

## 9. 练习

1. 给 `/actuator/prometheus` 加一个自定义业务指标 `orders_created_total`。
2. 用 JSON 日志重跑一次请求，用 `traceId` 在 Loki 里串出完整调用。
3. 写一条 Grafana 告警：熔断器打开持续 1 分钟触发。
