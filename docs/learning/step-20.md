# Step 20：事务消息与 Outbox

> 目标：订单创建成功后，**一定**有一条对应的“订单创建事件”被可靠投递；即使数据库提交后进程立刻崩溃，事件也不会丢。
>
> 本步没有安装 RocketMQ/Kafka，使用本地日志发布器把完整流程跑通；生产替换 `OrderEventPublisher` 的实现即可。

---

## 1. 先看一个错误做法

```java
@Transactional
public void createOrder(...) {
    orderMapper.insert(order);          // ① 本地事务
    rocketMQTemplate.send("order-created", event); // ② 网络调用
}
```

这段代码有两个不可控点：

1. **② 成功、① 回滚**：消息已经发出去，订单却不存在，下游拿到“幽灵订单”。
2. **① 成功、② 失败**：订单已落库，消息没发出去，下游永远不知道这笔订单。

数据库事务管不了 MQ，这就是典型的 **双写不一致**。

> 先发消息再写库同样不行；两个系统没有共同的提交协议。

---

## 2. Outbox 的核心思路

把“要发的事件”当成业务数据，**和订单写在同一个本地事务里**：

```
BEGIN
  INSERT INTO orders ...
  INSERT INTO order_outbox (event_id, ..., status='PENDING')
COMMIT
```

事务提交后，再由一个后台轮询器：

```
SELECT ... FROM order_outbox WHERE status='PENDING' AND next_retry_at <= NOW()
  -> publish(event)
  -> UPDATE order_outbox SET status='SENT', sent_at=NOW()
```

这样：

- 订单和事件要么都成功，要么都回滚；
- 投递失败不影响下单，事件留在表里等重试；
- 进程崩溃后，重启继续扫表，事件不丢。

代价：**至少一次（at-least-once）**，不是 exactly-once。

---

## 3. 本步代码地图

| 文件 | 作用 |
|---|---|
| `db/migration/V4__add_order_outbox.sql` | outbox 表、唯一键、待投递索引 |
| `order/OrderCreatedEvent.java` | 事件 record + `of(Order)` 工厂 |
| `outbox/OrderOutboxEvent.java` | outbox 行实体，`pending()` / `toEvent()` |
| `outbox/OrderOutboxMapper.java` | insert / findPending / markSent / markFailed |
| `resources/mapper/OrderOutboxMapper.xml` | SQL |
| `outbox/OrderOutboxService.java` | `@Transactional append(event)` |
| `outbox/OrderEventPublisher.java` | 发布抽象 |
| `outbox/LoggingOrderEventPublisher.java` | 本地日志实现 |
| `outbox/OrderOutboxPublisher.java` | `@Scheduled` 轮询、重试、标记 |

`OrderService.create` 在订单插入、幂等记录写入之后调用：

```java
outboxService.append(OrderCreatedEvent.of(order));
```

`append` 标了 `@Transactional`，默认传播级别 `REQUIRED`，所以它加入 `create` 的同一个事务。

---

## 4. 表设计的关键点

```sql
event_id     VARCHAR(64) NOT NULL UNIQUE
aggregate_id BIGINT      NOT NULL
status       VARCHAR(20) NOT NULL DEFAULT 'PENDING'
retry_count  INT         NOT NULL DEFAULT 0
next_retry_at TIMESTAMP  NOT NULL
INDEX idx_order_outbox_pending (status, next_retry_at, id)
```

- `event_id` 唯一：消费端幂等键，也是排查线索。
- `status + next_retry_at` 联合索引：轮询只扫“该发的”，不会全表扫。
- `next_retry_at` 支持退避：失败后不是立刻重试，避免打爆下游。
- `sent_at` 便于统计“从下单到事件发出”的延迟。

> 生产通常还会存 `payload JSON`、`schema_version`、`trace_id`、`partition_key`。
> 本步为了教学把订单字段直接展开，查询和断言更直观。

---

## 5. 轮询与重试

`OrderOutboxPublisher`：

```java
@Scheduled(fixedDelayString = "${app.outbox.poll-interval-ms:2000}")
public void publishPending() {
    publishBatch();
}
```

每条事件：

1. `eventPublisher.publish(event)`
2. 成功：`markSent(id)`，`status='SENT'`，`sent_at=NOW()`
3. 失败：`retry_count+1`，`next_retry_at = now + min(60, 2^retryCount)`，`status` 保持 `PENDING`

退避上限 60 秒，避免无限增长；生产还会加最大重试次数 + 死信表/告警。

`findPending` 的条件：

```sql
WHERE status = 'PENDING'
  AND next_retry_at <= NOW()
ORDER BY id
LIMIT #{limit}
```

`next_retry_at` 使用“略早于当前时间”的初始值，避免 MySQL `TIMESTAMP` 秒级精度导致第一次轮询白等一个周期。这个坑在测试里真实出现过：插入时间 `.926`，`NOW()` 是 `.000`，`<=` 不成立，`findPending` 返回 0。

---

## 6. 为什么是“至少一次”

考虑这个顺序：

```
publish 成功
markSent 失败（数据库连接断了/进程被 kill）
```

重启后事件仍是 `PENDING`，会被再次投递。所以：

- **生产者**：至少一次；
- **消费者**：必须按 `eventId` 去重（唯一表、Redis SETNX、业务状态机都行）。

不要承诺 exactly-once。RocketMQ 事务消息、Kafka 事务也都有边界；跨库跨 MQ 的“绝对一次”通常要靠消费端幂等。

---

## 7. 多实例下的重复投递

两个订单服务实例同时轮询，可能同时读到同一条 `PENDING`：

- 两个都 publish → 下游收到两次；
- 两个都 markSent → 第二次更新影响 0 行，但消息已经重复。

本步的单机实现接受这个语义（消费端幂等）。生产可选：

1. `SELECT ... FOR UPDATE SKIP LOCKED` 抢占行；
2. 用 `status='SENDING'` + 超时回收；
3. 按 `aggregate_id` 哈希到固定实例；
4. 直接使用 MQ 的事务消息/CDC（Debezium 读 binlog）。

---

## 8. 和 RocketMQ 事务消息的关系

RocketMQ 事务消息流程：

```
发送 half message -> 执行本地事务 -> commit/rollback -> 回查
```

它解决的是“本地事务与消息提交”的原子性，和 outbox 目标一致。区别：

| | Outbox | RocketMQ 事务消息 |
|---|---|---|
| 依赖 | 只要有数据库 | 依赖 RocketMQ |
| 事件可见性 | 自己在表里可查 | 在 broker |
| 补偿 | 自己写轮询/重试 | broker 回查 |
| 适用 | 多 MQ、想留审计 | 已深度使用 RocketMQ |

很多公司最终选 outbox + CDC，因为事件表就是最可靠的“发件箱”，也方便回放和审计。

---

## 9. 本步验证

### 9.1 测试

```powershell
$env:DB_PASSWORD='123456'
.\order-service\mvnw.cmd -q test
```

覆盖：

- `OrderServiceTest`：创建订单时 `append` 被调用，事件里带订单 id；幂等重放不再发事件。
- `OrderOutboxPublisherTest`：发布成功标记 `SENT`；发布失败写 `retry_count` 和 `next_retry_at`。
- `OrderOutboxIntegrationTest`：真实 MySQL 下创建订单 → 查到 `PENDING` → 手动 `publishBatch()` → 不再出现在待投递列表。

### 9.2 真机（5 秒轮询便于观察）

```powershell
$env:DB_PASSWORD='123456'
.\mvnw.cmd -q spring-boot:run "-Dspring-boot.run.arguments=--app.outbox.poll-interval-ms=5000"
```

登录并创建订单（PowerShell 用 ASCII 商品名避免编码干扰）：

```powershell
$login = Invoke-RestMethod -Method Post -Uri 'http://localhost:8080/api/auth/login' `
  -Body '{"username":"demo","password":"demo123"}' -ContentType 'application/json'
$token = $login.data.token
$created = Invoke-RestMethod -Method Post -Uri 'http://localhost:8080/api/orders' `
  -Headers @{ Authorization = "Bearer $token" } `
  -Body '{"productName":"outbox-live","quantity":1,"totalAmount":39.90}' `
  -ContentType 'application/json; charset=utf-8'
$created.data.id
```

查 outbox：

```sql
SELECT id, event_id, aggregate_id, status, retry_count, sent_at
FROM order_outbox
WHERE aggregate_id = 1052;
```

本次结果：

```
id  event_id                              aggregate_id  status  retry_count  sent_at
4   ee0060ac-f579-48bd-832e-e610e19ae57e  1052          SENT    0            2026-12-06 23:15:27
```

日志同时出现：

```
publish order-created eventId=ee0060ac-... orderId=1052 product=outbox-live quantity=1
```

说明：HTTP 创建成功 → 同一事务写入 outbox → 5 秒内轮询投递 → 标记 SENT。

---

## 10. 常见坑

1. **在 `create` 里直接 `publish`**：又回到双写；必须只写 outbox。
2. **`append` 用 `REQUIRES_NEW`**：订单回滚了事件还在，直接制造幽灵事件。
3. **忘记幂等**：重试/重复投递会让下游重复扣库存、重复发券。
4. **轮询无索引**：`status` 低基数，必须联合 `next_retry_at`，否则全表扫。
5. **失败不设上限**：毒消息无限重试，拖垮轮询器；要死信 + 告警。
6. **把 outbox 当业务表查**：它是投递基础设施，业务查询走订单表。
7. **多实例无锁**：重复投递可接受，但要知道语义；不能既要求 exactly-once 又不做消费端幂等。
8. **事件字段直接耦合表结构**：生产用 payload + schema 版本，避免加字段就破坏消费者。

---

## 11. 练习

1. 给 outbox 加 `trace_id`，把 `TraceIdFilter` 的 MDC 值写进去。
2. 实现 `status='SENDING'` + 30 秒超时回收，比较和 `SKIP LOCKED` 的差异。
3. 写一个假的 `OrderEventPublisher`，前两次抛异常、第三次成功，验证退避时间。
4. 给 `OrderCreatedEvent` 加 `schemaVersion`，消费端如何兼容旧事件？
5. 用 `SELECT ... FOR UPDATE SKIP LOCKED` 改 `findPending`，写两个线程的并发测试。

---

## 12. 自检

- [ ] 能画出“订单 + outbox 同事务”的提交边界
- [ ] 能解释为什么不能先发 MQ 再写库
- [ ] 能说出至少一次和 exactly-once 的区别
- [ ] 能说出 `event_id` 在消费端怎么用
- [ ] 能解释 `next_retry_at` 索引的作用
- [ ] 知道多实例轮询会重复投递，以及三种治理方案
- [ ] 知道 RocketMQ 事务消息和 outbox 的取舍

---

## 13. 下一步

Step 21：可观测性与上线——Prometheus 指标、结构化日志、健康检查、K8s 探针/资源限制/HPA、滚动发布与回滚。

> Docker 未安装，K8s 部分只能提供清单和讲解，会明确标注“未本机验证”，不伪装成已跑通。
