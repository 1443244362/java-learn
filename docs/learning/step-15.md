# Step 15：服务间 HTTP 调用（RestClient）

> 目标：让订单服务真正调用商品服务和库存服务，并处理“下游 404 / 409 / 超时/宕机”这些分布式系统里必然出现的分支。

## 1. 为什么不是直接查对方的库

拆服务后最容易犯的错，是订单服务直接连商品库、库存库：

```text
order-service ──SQL──> product_db
              └─SQL──> inventory_db
```

这样表结构一改，三个服务一起挂；对方想换存储、加缓存、做权限，也绕不开你。**服务边界首先是数据所有权边界**：商品数据只能由 product-service 写，库存只能由 inventory-service 写，订单服务通过 HTTP 拿。

代价是：网络会超时、对方会宕机、响应会重复/乱序。这一节就是处理这些代价。

## 2. 调用链

```text
GET  /api/orders/{id}/detail
  └─ order-service 查本地 orders
  └─ GET product-service /api/products?name=...
  └─ 返回 order + product + productResolved

POST /api/orders/{id}/reserve-stock
  └─ order-service 查本地 orders
  └─ GET product-service /api/products?name=...   （拿 productId）
  └─ POST inventory-service /api/inventory/{productId}/reserve?quantity=...
```

这是**同步编排**：实现简单、一致性好解释；缺点是订单接口的可用性变成“订单服务 × 商品服务 × 库存服务”的乘积。后面会用超时、熔断、异步消息、Saga 逐步降低耦合。

## 3. 代码地图

| 文件 | 作用 |
|---|---|
| `order-service/.../integration/RestClientConfig.java` | 两个 `RestClient` Bean，base URL 可配置，连接 1s / 读 2s 超时 |
| `.../integration/ProductClient.java` | 按名称查商品；404 → `Optional.empty()`，其他错误 → `RemoteServiceException` |
| `.../integration/InventoryClient.java` | 预占库存；409 → `StockConflictException`，其他错误 → `RemoteServiceException` |
| `.../integration/OrderIntegrationController.java` | 聚合接口：`/detail`、`/reserve-stock` |
| `.../integration/OrderDetail.java` | `order + product + productResolved` 聚合 DTO |
| `.../integration/RemoteServiceException.java` | 下游不可用，统一映射 502 |
| `.../integration/StockConflictException.java` | 库存不足，映射 409 |
| `.../integration/ProductNotResolvedException.java` | 订单里的商品名在商品服务找不到，映射 404 |

关键取舍：**远程调用放在独立的 integration/application 层，不塞进 `OrderService`**。订单核心服务只关心订单状态机、事务和幂等；跨服务编排是另一层职责，后面拆成独立 BFF/编排服务也更容易。

## 4. RestClient 与超时

```java
SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
factory.setConnectTimeout(1_000);
factory.setReadTimeout(2_000);
RestClient client = RestClient.builder()
        .baseUrl(baseUrl)
        .requestFactory(factory)
        .build();
```

必须显式设超时。默认“无限等”在对方半死时会把 Tomcat 线程、连接池、上游请求全部拖死，故障从下游扩散到整个调用链。

配置项：

```yaml
clients:
  product:
    base-url: ${PRODUCT_SERVICE_URL:http://localhost:8081}
  inventory:
    base-url: ${INVENTORY_SERVICE_URL:http://localhost:8082}
```

本地直接跑；Compose/K8s 里用环境变量覆盖成服务名。现在还是“写死地址”，step 16 会换成 Nacos 服务发现。

## 5. 错误语义：404 / 409 / 502 要分清

| 场景 | 下游返回 | 订单服务返回 | code |
|---|---|---|---|
| 订单不存在 | 本地查不到 | 404 | `ORDER_NOT_FOUND` |
| 商品名查不到 | product 404 | 详情 200（`productResolved=false`）；预占 404 | `PRODUCT_NOT_FOUND` |
| 库存不足 | inventory 409 | 409 | `INSUFFICIENT_STOCK` |
| 下游超时/宕机/5xx/返回体为空 | 网络异常或 5xx | 502 | `DEPENDENCY_UNAVAILABLE` |
| 库存服务 400（参数错） | 400 | 502 | `DEPENDENCY_UNAVAILABLE` |

两个容易错的地方：

1. **不要把下游 404 统一吞成 200。** 详情接口可以降级返回订单 + `productResolved=false`，但“预占库存”没有商品 ID 就无法继续，必须 404。
2. **不要把下游 500 原样透传。** 调用方会以为是订单服务内部错误；统一 502 + `DEPENDENCY_UNAVAILABLE`，并记录下游服务名和 upstreamStatus，方便排障。

## 6. 本地联调

三个进程分别启动：

```powershell
# 终端 1
cd product-service
mvn spring-boot:run

# 终端 2
cd inventory-service
mvn spring-boot:run

# 终端 3
cd order-service
$env:DB_PASSWORD='123456'
.\mvnw.cmd spring-boot:run "-Dspring-boot.run.arguments=--server.port=18085"
```

先登录拿 token：

```powershell
$login = Invoke-RestMethod -Method Post `
  -Uri 'http://localhost:18085/api/auth/login' `
  -ContentType 'application/json' `
  -Body ([Text.Encoding]::UTF8.GetBytes('{"username":"demo","password":"demo123"}'))
$token = $login.data.token
$headers = @{ Authorization = "Bearer $token" }
```

创建订单（**中文 body 必须显式 UTF-8 字节**，否则 Windows PowerShell 可能按 Latin-1 发送，数据库里会变成 `????`）：

```powershell
$body = '{"productName":"机械键盘","quantity":1,"totalAmount":299.00}'
$created = Invoke-RestMethod -Method Post `
  -Uri 'http://localhost:18085/api/orders' `
  -Headers $headers `
  -ContentType 'application/json; charset=utf-8' `
  -Body ([Text.Encoding]::UTF8.GetBytes($body))
$id = $created.data.id
```

聚合查询与预占：

```powershell
Invoke-RestMethod -Uri "http://localhost:18085/api/orders/$id/detail" -Headers $headers
Invoke-RestMethod -Method Post -Uri "http://localhost:18085/api/orders/$id/reserve-stock" -Headers $headers
```

已实测：

- 创建 `机械键盘` 订单 → `id=1021`；
- `/detail` → `productResolved=true`，`product.name=机械键盘`，`price=299.00`；
- `/reserve-stock` → `productId=1, available=9, reserved=1`；
- 数量 100 的订单预占 → 409；
- 商品名不存在 → 详情 `productResolved=false`、预占 404。

## 7. 常见坑

1. **只测 200，不测 404/409/502。** 分布式系统里错误分支才是常态；`OrderIntegrationControllerTest` 覆盖了 7 个场景。
2. **POST 预占失败后盲目重试。** 预占不是幂等操作，网络超时后对方可能已经扣了库存；重试必须带幂等键，或者先查询预占状态。
3. **循环里逐条远程调用。** 列表页 N 条订单查 N 次商品，延迟线性放大；应批量接口/并发受限/本地缓存。
4. **把下游 DTO 直接当自己的 API。** 商品服务改字段会破坏订单 API；这里用 `ProductView` 显式转换。
5. **没有超时/重试/熔断。** 2 秒读超时只是第一道闸；重试要区分幂等，后面 Sentinel/Resilience4j 再做熔断。
6. **共享数据库“假拆分”。** 一旦订单服务直接查商品表，服务边界就名存实亡。
7. **中文编码。** Windows 下 `Invoke-RestMethod` 字符串 body 可能按 Latin-1 编码；用 UTF-8 字节发送，或统一用 curl/测试代码。
8. **分布式事务。** 现在只是“预占”，没有“确认/释放”；订单取消或支付失败会留下预占库存，step 17/18 用消息/补偿处理。

## 8. 练习

1. 给订单表加 `product_id`，创建时调商品服务解析并保存；查询详情时按 id 查，避免名称变更导致查不到。
2. 给 `ProductClient` 加“批量按 id 查询”，把详情接口的 N 次调用降为 1 次。
3. 用 `MockRestServiceServer` 或本地 WireMock 写 `ProductClientTest`，覆盖 200/404/超时。
4. 把 `/reserve-stock` 改成“预占 + 确认 + 释放”三态，并画出一致性时序图。
5. 把同步调用改成“订单创建后发消息，库存异步预占”，比较用户体验与一致性差异。

## 9. 自检

- 能解释为什么订单服务不能直接查商品库；
- 能说出 404/409/502 各自的业务含义和触发条件；
- 知道连接超时和读超时分别防什么；
- 能解释 `productResolved=false` 为什么不是 500；
- 知道预占接口为什么不能无脑重试；
- 能画出现在这条同步调用链，并指出它最脆弱的一环。
