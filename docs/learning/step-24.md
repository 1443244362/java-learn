# Step 24：Seata 分布式事务

> 目标：解决「下单成功 + 扣库存失败」这类跨服务一致性。理解 AT / TCC / Saga 三种模式，以及什么时候不该用分布式事务。

## 1. 问题

拆服务后，原来一个 `@Transactional` 覆盖的本地事务，变成跨服务调用：

```text
order-service 创建订单 ── 成功
inventory-service 扣库存 ── 失败  → 订单已建、库存没扣，不一致
```

本地事务管不了网络上的另一个服务。

## 2. 三种模式对比

| 模式 | 侵入性 | 一致性 | 适用 |
|---|---|---|---|
| **AT** | 低（注解） | 最终一致，自动补偿 | 关系型 DB 的简单增删改 |
| **TCC** | 高（要写 Try/Confirm/Cancel） | 最终一致，业务可控 | 需要精细控制的资源（冻结/扣减） |
| **Saga** | 中（写正向+补偿） | 最终一致 | 长流程、跨多个服务/异构 |

- **AT**：Seata 代理 SQL，自动生成反向补偿（undo log），适合「下单+扣库存」这类简单场景。
- **TCC**：把每个操作拆成 Try（预留）/ Confirm（确认）/ Cancel（释放），库存用「冻结」而非直接扣减，需要业务自己实现三态。
- **Saga**：没有全局锁，靠补偿事务回滚，适合长事务和无法用 AT 的场景。

## 3. AT 模式接入

依赖（版本以 SCA BOM 为准）：

```xml
<dependency>
  <groupId>com.alibaba.cloud</groupId>
  <artifactId>spring-cloud-starter-alibaba-seata</artifactId>
</dependency>
```

业务入口加 `@GlobalTransactional`：

```java
@GlobalTransactional
public OrderResponse createOrder(...) {
    orderService.create(...);          // 本地事务
    inventoryClient.deduct(...);       // 远程调用（Feign 透传 xid）
}
```

Seata 通过全局事务协调器（TC）协调各服务的分支事务（RM），失败时自动按 undo log 回滚已提交的分支。

## 4. 什么时候不该用分布式事务

分布式事务有代价：锁、性能、复杂度、故障面。优先考虑：

1. **能否避免**——接口设计成幂等可重试；
2. **能否用最终一致**——消息 + 补偿（outbox + 消费方做补偿）；
3. **能否本地事务 + 定期对账**——能容忍短暂不一致的业务。

只有强一致性要求高、又无法避免跨库写，才用 Seata。

## 5. 常见坑

| 坑 | 说明 |
|---|---|
| 所有跨服务都上分布式事务 | 锁长、吞吐骤降，不如最终一致 |
| AT 模式不支持所有 SQL | 无主键/批量更新等场景要确认 |
| TCC 的空回滚/悬挂 | 补偿接口要处理「Try 没成功就 Cancel」 |
| 忘配 `@GlobalTransactional` | 各分支各自提交，等于没做 |
| Seata 单点 | TC 需集群 + 存储高可用 |
| 长事务 | 锁持有越久，死锁和超时越多 |

## 6. 练习

1. 用 AT 模式跑通「下单 → 扣库存」，人为让扣库存失败，观察订单回滚。
2. 把库存改成 TCC 三态（Try 冻结 / Confirm 扣减 / Cancel 释放），对比 AT 的差异。
3. 讨论：为什么「先模块化单体」之后，很多场景其实用消息 + 补偿就够了，不必上 Seata。
