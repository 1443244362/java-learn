# Step 07：分页与稳定错误码

> 目标：列表接口支持分页和状态过滤；错误响应从“给人看的 message”升级为“机器可判断的 code + HTTP 状态码”。

## 1. 为什么不能直接返回全部订单

订单表会越来越大。`SELECT * FROM orders` 有三个问题：

- 数据库要扫描/排序全部行，越往后越慢；
- 网络传输和 JSON 序列化占用内存；
- 前端一次渲染几万行没有意义。

分页的本质是：**一次只取一页，同时告诉调用方总共有多少条**。

## 2. offset 分页

```sql
SELECT ... FROM orders
WHERE status = ?
ORDER BY created_at DESC, id DESC
LIMIT ? OFFSET ?;
```

`offset = page * size`。比如 `page=1,size=20` 跳过前 20 条。

优点：实现简单，能直接跳到第 N 页。
缺点：`OFFSET 100000` 时数据库仍要先数过前 10 万行；深分页会越来越慢，而且期间有新订单插入会导致页边界漂移。

生产上深分页通常改用 **keyset（游标）分页**：

```sql
WHERE (created_at, id) < (?, ?)
ORDER BY created_at DESC, id DESC
LIMIT ?;
```

本步先用 offset，把“分页协议”跑通；keyset 留作练习。

## 3. 为什么要单独 count

`total` 不能从当前页推断，必须另查：

```sql
SELECT COUNT(*) FROM orders WHERE status = ?;
```

两次查询之间数据可能变化，所以 `total` 和 `items` 不是同一个快照。对大多数列表页可以接受；强一致场景要用同一事务/快照读。

`totalPages` 的计算：

```java
int totalPages = total == 0 ? 0 : (int) ((total + size - 1) / size);
```

空结果返回 0 页，而不是 1 页。

## 4. 响应结构

```json
{
  "success": true,
  "code": "OK",
  "data": {
    "items": [ ... ],
    "page": 0,
    "size": 20,
    "total": 3,
    "totalPages": 1
  },
  "message": "success"
}
```

`PageResponse<T>` 是通用分页壳，不绑定订单：

```java
public record PageResponse<T>(
        List<T> items,
        int page,
        int size,
        long total,
        int totalPages
) {
}
```

## 5. 参数校验

```java
@GetMapping
public ApiResponse<PageResponse<OrderResponse>> list(
        @RequestParam(defaultValue = "0") @Min(0) int page,
        @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size,
        @RequestParam(required = false) OrderStatus status) {
    return ApiResponse.success(orderService.findPage(status, page, size));
}
```

- `page` 从 1 开始，小于 1 拒绝；
- `size` 限制 1–100，防止 `size=1000000` 打爆数据库；
- `status` 不传就是全部；传非法枚举由 Spring 转成 400。

Controller 上的 `@Validated` 让方法参数上的约束生效；失败抛 `ConstraintViolationException`，由统一异常处理器转 400。

## 6. 稳定错误码

以前的响应只有 `message`，客户端只能靠中文文案判断错误，文案一改就坏。现在：

```json
{
  "success": false,
  "code": "ORDER_NOT_FOUND",
  "data": null,
  "message": "订单不存在：999"
}
```

约定：

- HTTP 状态码表达**错误类别**（400/404/409/500）；
- `code` 表达**稳定原因**，客户端用它做分支；
- `message` 只给人看，可以改。

`ErrorCode` 是普通字符串常量类。真实项目也可以改成枚举，但枚举序列化、跨服务兼容要额外考虑；先把“稳定字符串”这个契约立住。

## 7. 异常处理器的映射

| 异常 | HTTP | code |
|---|---|---|
| `MethodArgumentNotValidException` | 400 | `VALIDATION_FAILED` |
| `ConstraintViolationException` | 400 | `VALIDATION_FAILED` |
| `MethodArgumentTypeMismatchException` | 400 | `INVALID_PARAMETER` |
| `HttpMessageNotReadableException` | 400 | `MALFORMED_REQUEST` |
| `MissingServletRequestParameterException` | 400 | `MISSING_PARAMETER` |
| `NoResourceFoundException` / `NoHandlerFoundException` | 404 | `NOT_FOUND` |
| `HttpRequestMethodNotSupportedException` | 405 | `METHOD_NOT_ALLOWED` |
| `HttpMediaTypeNotSupportedException` | 415 | `UNSUPPORTED_MEDIA_TYPE` |
| `OrderNotFoundException` | 404 | `ORDER_NOT_FOUND` |
| `OrderStateException` | 409 | `ORDER_STATE_CONFLICT` |
| `OrderVersionConflictException` | 409 | `ORDER_VERSION_CONFLICT` |
| `IdempotencyConflictException` | 409 | `IDEMPOTENCY_CONFLICT` |
| 其他 `Exception` | 500 | `INTERNAL_ERROR` |

## 8. 改动地图

```text
common/
├── ErrorCode.java                  # 稳定错误码常量
├── ApiResponse.java                # 增加 code 字段
└── GlobalExceptionHandler.java     # 每个异常带 code
order/
├── PageResponse.java               # 通用分页壳
├── OrderMapper.java                # findPage / count
├── OrderService.java               # 组装分页结果
└── OrderController.java            # GET /api/orders
resources/mapper/OrderMapper.xml    # LIMIT/OFFSET + COUNT
```

## 9. 怎么验证

```powershell
# 第一页，每页 2 条
curl.exe "http://localhost:8080/api/orders?page=1&size=2"

# 只看 PAID
curl.exe "http://localhost:8080/api/orders?status=PAID"

# size 越界 → 400 VALIDATION_FAILED
curl.exe -i "http://localhost:8080/api/orders?size=0"
```

预期：`total` 是过滤后的总数，`totalPages` 向上取整；`size=0` 返回 400 且 `code=VALIDATION_FAILED`。

## 10. 常见坑

| 坑 | 说明 |
|---|---|
| `LIMIT #{size} OFFSET #{page}` 直接拼 | page 是页码，不是偏移量 |
| 不限制 size | 调用方可以一次拉全表 |
| 用 `total / size` 算页数 | 整除会少一页，必须向上取整 |
| 空结果返回 totalPages=1 | 空列表应为 0 页 |
| 只改 message 不改 code | 客户端仍然无法稳定判断 |
| 把所有 4xx 都写 400 | 404/405/409/415 有明确语义 |

## 11. 动手练习（约 30 分钟）

1. 把 offset 分页改成 `(created_at,id)` 游标分页，比较 SQL。
2. 给列表加 `productName` 模糊搜索，注意 LIKE 的索引失效问题。
3. 设计一个 `sort` 参数，并防止 SQL 注入（只允许白名单字段）。

## 12. 自检清单

- [ ] 能解释 offset 分页在深页时为什么慢。
- [ ] 能说出 `total` 和 `items` 为什么可能不一致。
- [ ] 能区分 HTTP 状态码与业务 code 的职责。
- [ ] 知道 `@Validated` 与 `@Valid` 分别用在哪。
