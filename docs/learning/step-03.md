# Step 03：创建订单

> 目标：让 `POST /api/orders` 完成一次真实写入，并返回 201 与 `Location`。

## 1. 为什么先写“创建”而不是直接做完整 CRUD

创建订单同时涉及：

- HTTP 方法语义：POST 创建资源；
- 状态码：成功返回 201，而不是 200；
- 主键回填：数据库自增 id 要回写到 Java 对象；
- 事务边界：插入是写操作，必须能回滚；
- DTO：请求体与数据库实体分离。

这一条链路跑通后，后面的状态流转、分页、幂等都是在它上面加规则。

## 2. 改动地图

```text
order/
├── CreateOrderRequest.java   # 请求 DTO
├── OrderStatus.java          # 状态枚举
├── OrderController.java      # POST /api/orders
├── OrderService.java         # @Transactional create
├── OrderMapper.java          # insert
└── resources/mapper/OrderMapper.xml
```

## 3. 接口契约

```http
POST /api/orders
Content-Type: application/json

{
  "productName": "键盘",
  "quantity": 2,
  "totalAmount": 199.00
}
```

成功：

```http
HTTP/1.1 201 Created
Location: /api/orders/7
Content-Type: application/json
```

```json
{
  "success": true,
  "data": {
    "id": 7,
    "productName": "键盘",
    "quantity": 2,
    "totalAmount": 199.00,
    "status": "CREATED"
  },
  "message": "success"
}
```

## 4. 关键代码

Controller 只做三件事：接收 DTO、调用 Service、组织 HTTP 响应。

```java
@PostMapping
public ResponseEntity<ApiResponse<OrderResponse>> create(
        @RequestBody CreateOrderRequest request) {
    OrderResponse created = orderService.create(request);
    return ResponseEntity.created(URI.create("/api/orders/" + created.id()))
            .body(ApiResponse.success(created));
}
```

Service 负责业务对象组装和事务：

```java
@Transactional
public OrderResponse create(CreateOrderRequest request) {
    Order order = new Order();
    order.setProductName(request.productName());
    order.setQuantity(request.quantity());
    order.setTotalAmount(request.totalAmount());
    order.setStatus(OrderStatus.CREATED.name());
    orderMapper.insert(order);
    return toResponse(order);
}
```

MyBatis 回填主键：

```xml
<insert id="insert" useGeneratedKeys="true" keyProperty="id">
    INSERT INTO orders (product_name, quantity, total_amount, status, updated_at, version)
    VALUES (#{productName}, #{quantity}, #{totalAmount}, #{status}, NOW(), 0)
</insert>
```

`created_at` 由数据库默认值生成，`updated_at` 显式写 `NOW()`，`version` 从 0 开始。

## 5. 为什么返回 201 和 Location

REST 里 POST 创建资源的语义是：

- `201 Created`：资源已创建；
- `Location`：新资源的 URI，客户端可以接着 GET。

如果统一返回 200，前端和网关无法区分“查询成功”和“创建成功”，也不利于缓存、监控和契约测试。

## 6. 怎么验证

```powershell
cd order-service
$env:DB_PASSWORD='你的本地密码'
.\mvnw.cmd spring-boot:run
```

```powershell
curl.exe -i -X POST http://localhost:8080/api/orders `
  -H "Content-Type: application/json" `
  -d '{\"productName\":\"键盘\",\"quantity\":2,\"totalAmount\":199.00}'
```

预期：`201`、`Location: /api/orders/{id}`，再 GET 该 id 能看到同一条记录。

## 7. 常见坑

| 坑 | 说明 |
|---|---|
| 返回 200 | POST 创建资源应使用 201 + Location |
| id 为 null | 检查 `useGeneratedKeys` 和 `keyProperty` |
| 插入后查不到 | 确认事务提交、连接池、库名一致 |
| 直接返回 `Order` | 会把 `version` 等内部字段暴露出去 |
| 不写 `updated_at` | 该列 `NOT NULL` 且无默认值时会插入失败 |

## 8. 动手练习（约 30 分钟）

1. 给 `OrderResponse` 加 `createdAt`，让创建响应也包含创建时间。
2. 把 `Location` 改成完整 URL（提示：`ServletUriComponentsBuilder`）。
3. 用 `EXPLAIN` 看一次按主键查询，确认走 `PRIMARY`。

## 9. 自检清单

- [ ] 能解释 201 与 200 的区别。
- [ ] 能解释 `useGeneratedKeys` 的作用。
- [ ] 能说出创建订单事务里哪一步可能失败、失败后应该回滚什么。
- [ ] 知道这一步还缺参数校验（下一步补）。
