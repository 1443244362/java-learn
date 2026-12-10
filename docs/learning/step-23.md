# Step 23：RocketMQ 消息

> 目标：把 step 20 的 Outbox「本地日志发布器」替换为真实 RocketMQ，理解消息的异步解耦、事务消息与消费幂等。

## 1. 消息解决什么

订单创建后要「扣库存 / 发券 / 通知」这些非核心动作，同步串行会让下单接口又慢又脆。改成：

```text
下单 → 落库 + 写 outbox → 事务提交 → 投递 order-created 事件 → 下游异步消费
```

消息的价值：**解耦、削峰、异步**。代价：**最终一致、需幂等**。

## 2. RocketMQ 核心概念

| 概念 | 含义 |
|---|---|
| NameServer | 路由注册中心（轻量，无状态） |
| Broker | 存储 + 转发消息 |
| Topic / Tag | 主题 / 子主题，用于过滤 |
| ProducerGroup / ConsumerGroup | 生产/消费组 |
| 普通消息 / 事务消息 / 顺序消息 / 延迟消息 | 不同投递语义 |

## 3. 依赖与配置（Spring Cloud Alibaba / RocketMQ starter）

```xml
<dependency>
  <groupId>org.apache.rocketmq</groupId>
  <artifactId>rocketmq-spring-boot-starter</artifactId>
  <version>2.3.0</version>
</dependency>
```

```yaml
rocketmq:
  name-server: ${ROCKETMQ_NAMESERVER:localhost:9876}
  producer:
    group: order-producer-group
```

## 4. 事务消息（解决双写不一致）

RocketMQ 事务消息流程：

```text
发送 half message → 执行本地事务 → commit / rollback → 失败则 broker 回查
```

它和 step 20 的 Outbox 目标一致：让「本地事务」和「消息」要么都成功、要么都回滚。区别是 Outbox 只需要数据库、事件可在表里审计；事务消息依赖 RocketMQ、由 broker 回查补偿。

> 生产常见组合：**Outbox + CDC**（读 binlog 投递），或直接 **RocketMQ 事务消息**。二选一即可，不要都上。

## 5. 消费端必须幂等

消息是「至少一次」投递，重试会重复。消费端按 `eventId`（或业务唯一键）去重：

- 唯一表 `INSERT ... ON DUPLICATE KEY` 抢占；
- Redis `SETNX` 幂等键；
- 业务状态机天然幂等（如「已支付」不再处理）。

## 6. 消费失败与重试

- 消费失败 → 按重试策略延迟重投；
- 达到最大次数 → 进死信队列（DLQ），告警 + 人工处理；
- 不要无限重试「毒消息」，否则拖垮整个消费组。

## 7. 常见坑

| 坑 | 说明 |
|---|---|
| 先发消息再写库 | 消息已发、库没写，幽灵事件 |
| 消费端不幂等 | 重试导致重复扣库存/重复发券 |
| 毒消息无限重试 | 阻塞队列，后面消息全卡住 |
| 消费慢导致堆积 | 需横向扩 consumer，或异步/批量 |
| 事务消息回查逻辑缺失 | 本地事务状态不明，消息悬空 |
| 顺序消息滥用 | 牺牲吞吐，非必要不用 |

## 8. 练习

1. 把 step 20 的 `OrderEventPublisher` 换成 RocketMQ，跑通「下单 → 投递 → 消费」。
2. 消费端写幂等：同一条 `eventId` 消费两次只生效一次。
3. 制造一条消费必失败的消息，观察重试与进入死信队列的过程。
