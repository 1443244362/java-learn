# Step 05：订单状态流转与乐观锁

> 目标：`PATCH /api/orders/{id}/status` 按状态机修改状态；并发修改时用 version 检测冲突，返回 409。

## 1. 为什么状态修改不能直接 `UPDATE status`

一个订单不是“想改成什么就改成什么”。例如：

- 已取消的订单不能改成已支付；
- 已完成的订单不能再取消；
- 两个运营同时点“支付”，只能有一个成功。

所以需要两样东西：

1. **状态机**：规定哪些流转合法；
2. **乐观锁**：防止后到的请求覆盖先到的修改。

## 2. 状态机

```text
CREATED ──► PAID ──► COMPLETED
   │
   └──────► CANCELLED

CANCELLED、COMPLETED 为终态
```

代码用枚举表达，而不是在 Controller 写一长串 if：

```java
public boolean canTransitionTo(OrderStatus target) {
    return switch (this) {
        case CREATED -> target == PAID || target == CANCELLED;
        case PAID -> target == COMPLETED;
        case CANCELLED, COMPLETED -> false;
    };
}
```

## 3. 接口契约

```http
PATCH /api/orders/1001/status
Content-Type: application/json

{
  "status": "PAID",
  "version": 0
}
```

成功：`200`，返回新状态和新 version。

```json
{
  "success": true,
  "data": {
    "id": 1001,
    "status": "PAID",
    "version": 1
  },
  "message": "success"
}
```

失败：

| 场景 | 状态码 |
|---|---|
| 订单不存在 | 404 |
| 状态流转非法 | 409 |
| version 过期（被别人改过） | 409 |
| status 不是枚举值 | 400 |
| version 缺失 | 400 |

## 4. 乐观锁 SQL

```sql
UPDATE orders
SET status     = #{status},
    version    = version + 1,
    updated_at = NOW()
WHERE id = #{id}
  AND version = #{version}
```

关键在 `AND version = #{version}`：

- 影响行数 1：更新成功，version 加 1；
- 影响行数 0：要么记录不存在，要么 version 已变，当前请求不能覆盖。

Service 里判断影响行数：

```java
int updated = orderMapper.updateStatus(id, request.status().name(), request.version());
if (updated == 0) {
    throw new OrderVersionConflictException(id);
}
```

## 5. 为什么请求必须带 version

如果客户端不带 version，服务端只能用“当前读到的 version”去更新，这等于没有锁：两个并发请求都能成功。

正确流程：

1. 客户端先 GET，拿到 `version`；
2. 用户操作后，把 `version` 原样带回；
3. 服务端用这个 version 做条件更新；
4. 冲突时返回 409，客户端刷新后重试。

这也是为什么 `OrderResponse` 要暴露 version，而 `Order` 实体不直接返回。

## 6. 改动地图

```text
order/
├── UpdateOrderStatusRequest.java   # status + version，Bean Validation
├── OrderStatus.java                # canTransitionTo 状态机
├── OrderNotFoundException.java     # 404
├── OrderStateException.java        # 非法流转 409
├── OrderVersionConflictException.java # 版本冲突 409
├── OrderController.java            # PATCH /{id}/status
├── OrderService.java               # 校验 + 条件更新
├── OrderMapper.java                # updateStatus(id, status, version)
└── resources/mapper/OrderMapper.xml
common/
└── GlobalExceptionHandler.java     # 三个异常 → 404/409
```

## 7. 怎么验证

先创建订单：

```powershell
curl.exe -s -X POST http://localhost:8080/api/orders `
  -H "Content-Type: application/json" `
  -d '{\"productName\":\"键盘\",\"quantity\":1,\"totalAmount\":19.90}'
```

记下返回的 `id` 和 `version`，再改状态：

```powershell
curl.exe -i -X PATCH http://localhost:8080/api/orders/1001/status `
  -H "Content-Type: application/json" `
  -d '{\"status\":\"PAID\",\"version\":0}'
```

再用旧的 `version: 0` 发一次，预期 `409`。

## 8. 常见坑

| 坑 | 说明 |
|---|---|
| 用 `id` 更新但不带 version | 并发下后写覆盖先写 |
| 先查再改但不在同一事务 | 查与改之间可能被别人插入修改 |
| version 用 `int` 且不递增 | 乐观锁失效 |
| 把所有失败都返回 400 | 404/409/400 语义不同，前端处理方式不同 |
| 状态用字符串随意拼 | 用枚举 + 数据库 CHECK 双重约束 |
| 冲突后自动重试 | 状态流转通常不能盲目重试，应让用户确认 |

## 9. 动手练习（约 30 分钟）

1. 给 `PAID -> CANCELLED` 增加“仅未发货可取消”的规则，需要哪些字段？
2. 把 409 响应补上 `currentVersion`，让前端知道最新版本。
3. 思考：如果两个请求同时把 CREATED 改成 PAID，第二个请求会得到什么？为什么？

## 10. 自检清单

- [ ] 能画出订单状态机。
- [ ] 能解释 `WHERE version = ?` 如何防止覆盖。
- [ ] 能区分 404、409、400 的使用场景。
- [ ] 知道为什么接口要返回 version。
