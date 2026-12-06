# Step 06：事务边界与创建幂等

> 目标：创建订单的“插订单 + 写幂等记录”在同一个事务里；同一个 `Idempotency-Key` 重复请求只产生一个订单。

## 1. 事务边界怎么画

一个事务应该覆盖“必须一起成功或一起失败”的写操作。创建订单至少包括：

```text
INSERT orders
INSERT order_idempotency
```

如果订单插入成功、幂等记录插入失败，但事务提交了，就会出现：

- 用户收到失败；
- 数据库却多了一个订单；
- 重试又创建一个，重复订单。

所以两步必须在同一个 `@Transactional` 方法里。

## 2. 幂等解决什么问题

网络超时、网关重试、用户连点，都会让同一个创建请求到达多次。没有幂等键时：

```text
POST /api/orders  → 订单 1001
POST /api/orders  → 订单 1002   # 重复
```

有幂等键时：

```text
POST /api/orders  Idempotency-Key: key-1 → 订单 1001
POST /api/orders  Idempotency-Key: key-1 → 订单 1001（重放）
```

## 3. 表设计

```sql
CREATE TABLE order_idempotency
(
    idempotency_key VARCHAR(64) NOT NULL,
    order_id        BIGINT      NOT NULL,
    created_at      TIMESTAMP   NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (idempotency_key),
    CONSTRAINT fk_order_idempotency_order
        FOREIGN KEY (order_id) REFERENCES orders (id)
);
```

主键就是幂等键。为什么用数据库唯一约束，而不是只靠 Java 的 `if (exists)`：

- 两个请求可能同时查到“不存在”；
- 然后都插入，产生两条记录；
- 唯一约束让数据库成为最终裁判，只有一个能成功。

## 4. 流程

```text
normalize key
  │
  ├─ key 为空 → 直接创建（不幂等）
  │
  └─ key 非空
       ├─ 查 order_idempotency
       │    ├─ 命中 → 查订单 → 返回第一次结果
       │    └─ 未命中 → 插订单 → 插幂等记录
       │                   └─ 唯一键冲突 → 409，客户端重试
```

关键代码：

```java
@Transactional
public OrderResponse create(CreateOrderRequest request, String idempotencyKey) {
    String key = normalizeKey(idempotencyKey);

    if (key != null) {
        Long existingOrderId = idempotencyMapper.findOrderIdByKey(key);
        if (existingOrderId != null) {
            return toResponse(orderMapper.findById(existingOrderId));
        }
    }

    Order order = new Order();
    // ... 填充字段
    orderMapper.insert(order);

    if (key != null) {
        try {
            idempotencyMapper.insert(key, order.getId());
        } catch (DuplicateKeyException exception) {
            throw new IdempotencyConflictException(key);
        }
    }

    return toResponse(order);
}
```

## 5. 并发下会发生什么

两个请求同时带 `key-1`：

1. 都查不到幂等记录；
2. 都插入订单（两个订单号）；
3. 都尝试插入 `key-1`；
4. 数据库唯一键只允许一个成功；
5. 失败的那个事务回滚，订单插入也一起回滚；
6. 返回 409，客户端重试后读到第一次的订单。

这是“先查再插”的经典竞态。真正保证正确性的不是 Java 判断，而是：

- 数据库唯一约束；
- 事务回滚；
- 客户端重试。

## 6. 为什么 409 而不是 500

幂等键冲突是**可预期的并发结果**，不是服务器 bug：

- 409 告诉客户端“这次没成功，但可以重试”；
- 500 会触发告警、雪崩重试，且客户端不知道能不能重试。

## 7. 改动地图

```text
order/
├── OrderController.java            # 读取 Idempotency-Key
├── OrderService.java               # 事务 + 查/写幂等
├── OrderIdempotencyMapper.java     # findOrderIdByKey / insert
├── InvalidIdempotencyKeyException.java
└── IdempotencyConflictException.java
resources/
├── mapper/OrderIdempotencyMapper.xml
└── db/migration/V3__add_order_idempotency.sql
common/
└── GlobalExceptionHandler.java     # 400 / 409
```

## 8. 怎么验证

连续发两次相同 key：

```powershell
$headers = @{ 'Idempotency-Key' = 'demo-key-1' }
$body = '{"productName":"键盘","quantity":1,"totalAmount":19.90}'

Invoke-RestMethod -Method Post -Uri http://localhost:8080/api/orders `
  -Headers $headers -ContentType 'application/json' -Body $body
Invoke-RestMethod -Method Post -Uri http://localhost:8080/api/orders `
  -Headers $headers -ContentType 'application/json' -Body $body
```

预期两次返回同一个 `id`。数据库里：

```sql
SELECT COUNT(*) FROM order_idempotency WHERE idempotency_key = 'demo-key-1';
-- 1
```

## 9. 常见坑

| 坑 | 说明 |
|---|---|
| 只查不建唯一索引 | 并发下仍会重复 |
| 订单和幂等记录分两个事务 | 中途失败会留下脏数据 |
| 捕获唯一键异常后继续提交 | 当前事务应回滚，让客户端重试 |
| 幂等键不设长度 | 超长键导致数据库错误 |
| 所有接口都强制幂等键 | 查询不需要；创建/支付类写接口才需要 |
| 把 409 当成失败重试无限次 | 应限制重试次数并复用第一次结果 |

## 10. 动手练习（约 30 分钟）

1. 给幂等记录加过期时间，讨论为什么不能立刻删除。
2. 把 409 响应补上 `Retry-After` 头。
3. 思考：如果第一次请求插入订单后、写幂等记录前进程崩溃，事务会怎样？

## 11. 自检清单

- [ ] 能说出为什么订单和幂等记录必须同一事务。
- [ ] 能解释数据库唯一约束在并发下的作用。
- [ ] 能区分“重复请求”和“重复业务”。
- [ ] 知道 409 与 500 的语义差异。
