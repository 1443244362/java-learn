# Step 19：超时、熔断与降级

> 目标：下游库存服务挂掉时，订单服务不要被拖死。连续失败后快速失败（熔断），5 秒后自动半开试探，恢复后重新放量。

## 1. 一次下游故障如何放大

同步调用链：

```text
gateway -> order-service -> inventory-service
```

如果库存服务变慢：

1. 订单服务的 Tomcat 线程都卡在等库存响应；
2. 线程池耗尽，订单服务连“查订单”都处理不了；
3. 网关继续把请求打进来，故障向上游蔓延；
4. 重试还会把下游压得更死。

这就是雪崩。解决它不是“加个 try-catch”，而是一组组合拳：

| 手段 | 解决什么 | 本项目 |
|---|---|---|
| 超时 | 不无限等 | HTTP 1s/2s + TimeLimiter 3s |
| 熔断 | 下游持续失败时快速失败 | Resilience4j CircuitBreaker |
| 降级 | 失败时给可用结果 | 商品缺失仍返回订单；库存失败明确报错 |
| 隔离 | 一个依赖不拖垮全部 | 按服务名独立熔断器 + 虚拟线程执行器 |
| 重试 | 瞬时抖动 | **没有盲目加重试**，见第 7 节 |

## 2. 超时分层

本项目有三层时间：

```text
连接超时 1s  -> 建立 TCP 连接
读超时   2s  -> 等下游响应
TimeLimiter 3s -> 整个调用（含排队/序列化）的上限
```

为什么 TimeLimiter 比读超时大：读超时是“socket 多久没数据”，TimeLimiter 是“业务调用总共允许多久”。如果 TimeLimiter 比读超时还小，读超时永远没机会触发；如果大很多，线程会被占用更久。一般 `TimeLimiter >= connect + read`，留一点余量。

`TimeLimiter` 需要用 Future 才能取消：

```java
Callable<InventoryView> callable = timeLimiter.decorateFutureSupplier(
        () -> executor.submit(() ->
                circuitBreaker.decorateSupplier(() -> doReserve(productId, quantity)).get()));
return callable.call();
```

执行器用 Java 21 虚拟线程：

```java
@Bean(destroyMethod = "close")
public ExecutorService resilienceExecutor() {
    return Executors.newVirtualThreadPerTaskExecutor();
}
```

阻塞 IO 用虚拟线程，不需要为每个下游维护一个大线程池；但**虚拟线程不等于无限并发**，下游连接池、DB 连接池仍然是瓶颈。

## 3. 熔断器状态机

```text
CLOSED --失败率>=50%（至少3次）--> OPEN
OPEN --等待5秒--> HALF_OPEN
HALF_OPEN --允许2次试探--> 成功 -> CLOSED
                         -> 失败 -> OPEN
```

配置：

```yaml
resilience4j:
  circuitbreaker:
    instances:
      inventoryService:
        sliding-window-size: 6
        minimum-number-of-calls: 3
        failure-rate-threshold: 50
        wait-duration-in-open-state: 5s
        permitted-number-of-calls-in-half-open-state: 2
        automatic-transition-from-open-to-half-open-enabled: true
        record-exceptions:
          - com.example.orderservice.integration.RemoteServiceException
```

关键参数：

- `minimum-number-of-calls: 3`：样本太少不熔断，避免启动时一次失败就打开。
- `sliding-window-size: 6`：最近 6 次调用，失败率 50% 即 3 次失败打开。
- `wait-duration-in-open-state: 5s`：打开后 5 秒内直接拒绝，不再打下游。
- `permitted-number-of-calls-in-half-open-state: 2`：半开只放 2 个请求试探，成功才恢复。
- `record-exceptions`：只把 `RemoteServiceException` 算失败；业务 404/409 不算下游故障。

## 4. 哪些异常算失败

| 情况 | 异常 | 是否熔断 | HTTP |
|---|---|---|---|
| 商品 404 | `Optional.empty()` | 否 | 200（降级） |
| 库存 409 | `StockConflictException` | 否 | 409 |
| 下游 5xx | `RemoteServiceException` | 是 | 502 |
| 连接拒绝/超时 | `RemoteServiceException(status=0)` | 是 | 502 |
| 熔断器打开 | `CircuitOpenException` | 不再调用 | 503 |

**业务失败和系统失败必须分开**：用户把库存买空（409）不是下游故障，不能因此熔断库存服务；否则一个热销商品会把整个库存链路熔断。

熔断打开时不再发 HTTP，直接返回：

```json
{
  "success": false,
  "code": "DEPENDENCY_UNAVAILABLE",
  "data": null,
  "message": "下游服务已熔断：inventory-service"
}
```

HTTP 503 表示“服务暂时不可用”，和“下游返回了 5xx”的 502 区分开，监控和告警才能分别统计。

## 5. 降级怎么做

降级不是统一返回 `null`，要按业务语义：

- 商品详情查不到：订单仍然可查，`productResolved=false`，这是**可降级**。
- 库存预占失败：不能假装成功，否则超卖；必须 409/503，这是**不可降级**。
- 推荐位/评论数：可以返回空列表/缓存旧值，这是**可降级**。

降级的底线：**不能牺牲一致性**。订单创建成功但库存没扣，比“下单失败”更糟。

## 6. 隔离

`productService` 和 `inventoryService` 是两个独立熔断器：

```java
circuitBreakerRegistry.circuitBreaker("productService");
circuitBreakerRegistry.circuitBreaker("inventoryService");
```

商品服务挂了，不应该让库存调用也快速失败。同理，不同下游要有独立连接池/线程池/信号量；Resilience4j 的 `Bulkhead` 就是做舱壁隔离的。

本项目用独立熔断器 + 虚拟线程，已经做到“状态隔离”；连接池隔离需要按下游拆 `RestClient` 连接池，生产再补。

## 7. 为什么没有随便加重试

重试只对**幂等 + 瞬时故障**有效：

- GET 查询可以重试；
- POST 创建订单不能盲目重试（会重复下单），除非有幂等键；
- 库存扣减重试可能重复扣；
- 下游已经过载时，重试会放大流量。

所以本项目选择“超时 + 熔断 + 明确报错”，没有加自动重试。要加重试，至少满足：幂等键、指数退避、抖动、最大次数、只重试 5xx/超时。

## 8. 真机验证

启动 product 8081、order 18085、gateway 8080，**故意不启动 inventory 8082**。

登录后连续 5 次调用：

```powershell
POST /api/orders/1021/reserve-stock
```

结果：

```text
CALL 1 HTTP=502 下游服务不可用：inventory-service
CALL 2 HTTP=502 下游服务不可用：inventory-service
CALL 3 HTTP=502 下游服务不可用：inventory-service
CALL 4 HTTP=503 下游服务已熔断：inventory-service
CALL 5 HTTP=503 下游服务已熔断：inventory-service
```

前 3 次填满滑动窗口，失败率 100% -> OPEN；第 4/5 次直接 503，没有发 HTTP。

启动 inventory 8082，等 6 秒（OPEN 5 秒 + 余量），再调用：

```text
RECOVERY HTTP=200
{"success":true,"data":{"productId":1,"available":9,"reserved":1}}
```

半开试探成功 -> CLOSED，恢复放量。

## 9. 监控指标

熔断器要能看到：

- `resilience4j.circuitbreaker.state`：当前状态（closed/open/half_open）；
- `resilience4j.circuitbreaker.failure.rate`：失败率；
- `resilience4j.circuitbreaker.calls`：成功/失败/被拒次数；
- 订单服务的 502/503 比例；
- 下游 P99 延迟。

只配熔断不看指标，等于“故障时自动快速失败，但没人知道为什么”。生产要接 Prometheus + 告警：熔断打开持续 1 分钟就告警。

## 10. 常见坑

1. **把 4xx 算作熔断失败**：用户输错参数导致整个服务熔断。
2. **熔断器全局一个**：一个下游挂，所有下游一起快速失败。
3. **没有半开**：恢复后永远拒绝，只能重启。
4. **超时比读超时还短**：读超时永远不触发，排查时看不到真实原因。
5. **重试没有幂等**：重复下单/重复扣库存。
6. **降级返回假成功**：库存没扣却告诉用户下单成功。
7. **只加熔断不加超时**：熔断打开前，线程已经被慢调用占满。
8. **没有监控**：熔断打开/关闭没有事件记录，故障复盘没有证据。

## 11. 练习

1. 把 `minimum-number-of-calls` 改成 10，观察前 9 次失败也不熔断。
2. 给 `productService` 和 `inventoryService` 配不同阈值，验证互不影响。
3. 用 `Bulkhead` 限制每个下游最多 20 个并发。
4. 给 GET 查询加一次重试（指数退避），POST 不加。
5. 把熔断状态通过 Micrometer 暴露到 `/actuator/metrics`，写一条告警规则。
6. 用 WireMock 模拟 3 秒慢响应，验证 TimeLimiter 3 秒先触发。

## 12. 自检

- 能画出 CLOSED/OPEN/HALF_OPEN 状态机；
- 能解释 502 与 503 的区别；
- 知道哪些异常应该计入熔断、哪些不应该；
- 能说出为什么 POST 不能盲目重试；
- 知道虚拟线程解决什么、不解决什么；
- 能说出熔断打开后如何恢复。
