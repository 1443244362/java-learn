# Step 02：查询订单与统一异常

> 目标：打通 `HTTP → Controller → Service → Mapper → MySQL → JSON` 的完整链路，并让 404/405/400 不被吞成 500。

## 1. 这一步解决什么问题

第一个接口选“按 id 查询”，因为它足够简单，能把分层、DTO、ORM 映射、异常处理一次串起来：

```text
GET /api/orders/1001
→ OrderController
→ OrderService
→ OrderMapper (MyBatis XML)
→ orders 表
→ OrderResponse JSON
```

## 2. 分层与数据对象

| 对象 | 位置 | 职责 |
|---|---|---|
| `Order` | `order/Order.java` | 数据库行（DO），字段与表列对应 |
| `OrderResponse` | `order/OrderResponse.java` | 对外的只读 DTO，不暴露 `version` 等内部字段 |
| `OrderMapper` | `order/OrderMapper.java` | 持久层接口，只返回 DO |
| `OrderService` | `order/OrderService.java` | 业务编排 + DO → DTO 映射 |
| `OrderController` | `order/OrderController.java` | HTTP 路由、状态码，不写业务规则 |
| `ApiResponse<T>` | `common/ApiResponse.java` | 统一 JSON 外壳 |

**为什么 Mapper 不直接返回 `OrderResponse`？**

如果持久层返回 Web DTO，Controller 想改字段会牵动 SQL 映射，Service 也无法复用同一份数据做业务判断。让 Mapper 返回 `Order`、Service 转 DTO，是让“数据库结构”和“接口契约”解耦。

## 3. MyBatis XML

`OrderMapper.java` 只声明：

```java
@Mapper
public interface OrderMapper {
    Order findById(Long id);
}
```

SQL 放在 `resources/mapper/OrderMapper.xml`：

```xml
<select id="findById" resultType="com.example.orderservice.order.Order">
    SELECT id, product_name, quantity, total_amount,
           status, created_at, updated_at, version
    FROM orders
    WHERE id = #{id}
</select>
```

`#{id}` 会走 JDBC 预编译参数，不是字符串拼接；这是防 SQL 注入的第一道线。`map-underscore-to-camel-case: true` 把 `product_name` 映射到 `productName`。

## 4. 统一响应与异常

成功：

```json
{
  "success": true,
  "data": {
    "id": 1001,
    "productName": "键盘",
    "quantity": 1,
    "totalAmount": 19.90,
    "status": "CREATED"
  },
  "message": "success"
}
```

不存在：

```json
{
  "success": false,
  "data": null,
  "message": "订单不存在：99"
}
```

`GlobalExceptionHandler` 的关键不是“捕获所有异常”，而是**保留客户端错误的状态码**：

| 异常 | 状态码 |
|---|---|
| `MethodArgumentTypeMismatchException` | 400 |
| `MethodArgumentNotValidException` | 400 |
| `HttpMessageNotReadableException` | 400 |
| `MissingServletRequestParameterException` | 400 |
| `NoResourceFoundException` / `NoHandlerFoundException` | 404 |
| `HttpRequestMethodNotSupportedException` | 405 |
| `HttpMediaTypeNotSupportedException` | 415 |
| 其他 `Exception` | 500 + error 日志 |

如果只写一个 `@ExceptionHandler(Exception.class)` 返回 500，Spring 原本准备好的 404/405 会被覆盖，前端和监控都会误判。

## 5. 怎么验证

```powershell
cd order-service
$env:DB_PASSWORD='你的本地密码'
.\mvnw.cmd spring-boot:run
```

```powershell
curl.exe -i http://localhost:8080/api/orders/1001
curl.exe -i http://localhost:8080/api/orders/999999
curl.exe -i http://localhost:8080/api/orders/abc
curl.exe -i -X POST http://localhost:8080/api/orders/1001
curl.exe -i http://localhost:8080/api/nope
```

预期：`200 / 404 / 400 / 405 / 404`，且响应体都是统一 JSON。

## 6. 常见坑

| 坑 | 说明 |
|---|---|
| `@MapperScan` 漏了 | 启动时找不到 Mapper Bean；本项目用 `@Mapper` 单接口扫描 |
| XML 没被加载 | 检查 `mybatis.mapper-locations: classpath:mapper/*.xml` |
| 下划线字段为 null | 检查 `map-underscore-to-camel-case` 或写 `resultMap` |
| 404 变 500 | 不要用 `Exception` 兜底覆盖 `NoResourceFoundException` |
| 返回实体 | 会把 `version`、内部字段暴露出去，后续改表即破坏接口 |

## 7. 动手练习（约 30 分钟）

1. 给 `OrderResponse` 加一个 `createdAt` 字段，从 `Order` 映射，观察接口变化。
2. 故意把 `OrderMapper.xml` 的 `product_name` 拼错，看看是启动报错还是运行时报错。
3. 把 `GlobalExceptionHandler` 里 404 的 handler 注释掉，重跑 `/api/nope`，观察状态码变化。

## 8. 自检清单

- [ ] 能画出一次查询经过的 5 个组件。
- [ ] 能解释 DO / DTO / VO 的区别，以及为什么 Controller 不直接返回 DO。
- [ ] 能说出 `#{}` 和 `${}` 的安全差异。
- [ ] 能解释为什么不能用一个 `Exception` handler 包打天下。
