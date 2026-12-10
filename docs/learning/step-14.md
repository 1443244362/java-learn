# Step 14：拆分商品服务与库存服务

> 目标：从“一个订单服务”走到“按业务边界拆服务”。不是把 Controller 复制三份，而是让每个服务拥有自己的数据、接口和部署单元。

## 1. 为什么要拆

单体订单系统里，商品、库存、订单都在一个进程、一个库：

```text
order-service
  ├─ 商品查询
  ├─ 库存扣减
  └─ 订单创建
```

问题不是“代码放不下”，而是：

- 商品和库存的变更节奏、团队、故障域不同；
- 大促时库存服务先扛不住，不应该拖垮订单查询；
- 商品价格/库存规则变化，不应该重新发布订单服务；
- 一个库的表被多个模块直接写，边界会慢慢烂掉。

拆分的判断标准是**业务能力**，不是“表多不多”或“代码行数”。

## 2. 本项目的服务边界

```text
product-service    商品主数据：名称、价格
inventory-service  库存：可售数量、预占数量
order-service      订单：下单、状态、幂等、分页
```

数据所有权：

| 数据 | 归属 | 其他服务怎么拿 |
|---|---|---|
| 商品名称/价格 | product-service | HTTP 查询，不直连商品库 |
| 可售/预占库存 | inventory-service | HTTP 预占/查询，不直连库存库 |
| 订单 | order-service | 订单库只由订单服务写 |

**最重要的一条：不要共享数据库。** 共享库会让“拆分”变成“分布式单体”：服务可以独立部署，但 schema 一改全挂。

## 3. 当前工程结构

根 `pom.xml` 是聚合器：

```xml
<modules>
    <module>order-service</module>
    <module>product-service</module>
    <module>inventory-service</module>
</modules>
```

三个服务各自是 Spring Boot 应用，各自有：

```text
pom.xml
src/main/java/...
src/main/resources/application.yaml
Dockerfile
```

根目录执行：

```powershell
mvn -q -pl product-service,inventory-service test
mvn -q test          # 三个模块一起（order-service 需要 DB_PASSWORD）
```

## 4. 商品服务

端口 8081。

```java
@RestController
@RequestMapping("/api/products")
public class ProductController {

    @GetMapping("/{id}")
    public ResponseEntity<ApiResponse<Product>> findById(@PathVariable Long id) {
        return productService.findById(id)
                .map(product -> ResponseEntity.ok(ApiResponse.success(product)))
                .orElseGet(() -> ResponseEntity.status(404)
                        .body(ApiResponse.failure("PRODUCT_NOT_FOUND", "商品不存在：" + id)));
    }
}
```

数据：

```java
public record Product(Long id, String name, BigDecimal price) {}

Map.of(
    1L, new Product(1L, "机械键盘", new BigDecimal("299.00")),
    2L, new Product(2L, "人体工学椅", new BigDecimal("1299.00")),
    3L, new Product(3L, "显示器支架", new BigDecimal("399.00"))
);
```

教学阶段用内存 Map，目的是先讲清“服务边界”和“HTTP 契约”。真实项目这里应该是 MyBatis + 商品库，接口不变。

## 5. 库存服务

端口 8082。

```java
public record Inventory(Long productId, int available, int reserved) {}
```

接口：

| 方法 | 路径 | 说明 |
|---|---|---|
| GET | `/api/inventory/{productId}` | 查询可售/预占 |
| POST | `/api/inventory/{productId}/reserve?quantity=2` | 预占库存 |

预占实现：

```java
return inventories.compute(productId, (id, current) -> {
    if (current == null) {
        throw new InventoryNotFoundException(id);
    }
    if (current.available() < quantity) {
        throw new InsufficientStockException(id, current.available(), quantity);
    }
    return new Inventory(id, current.available() - quantity, current.reserved() + quantity);
});
```

`ConcurrentHashMap.compute` 对同一个 key 是原子的，教学阶段用它模拟“行锁”。真实落库应该是：

```sql
UPDATE inventory
SET available = available - #{quantity},
    reserved  = reserved + #{quantity},
    version   = version + 1
WHERE product_id = #{productId}
  AND available >= #{quantity};
```

影响行数为 0 就是库存不足或并发冲突。

错误语义：

| 场景 | 状态码 | code |
|---|---|---|
| 商品不存在 | 404 | `INVENTORY_NOT_FOUND` |
| 库存不足 | 409 | `INSUFFICIENT_STOCK` |
| quantity <= 0 | 400 | `VALIDATION_FAILED` |

## 6. 为什么库存要“预占”而不是直接扣减

下单流程通常是：

```text
创建订单（待支付）
  → 预占库存
  → 用户支付
  → 确认扣减
  → 超时未支付，释放预占
```

如果创建订单就直接扣库存，用户不付款，库存就被“吃掉”了。预占把“锁定”和“真正出库”分开，超时任务再释放。

本步只做预占；释放/确认留给后续订单状态与 MQ 步骤。

## 7. 测试

商品：

```text
ProductControllerTest
  ├─ 200：返回商品 JSON
  └─ 404：PRODUCT_NOT_FOUND
```

库存：

```text
InventoryServiceTest
  ├─ 预占后 available 减少、reserved 增加
  ├─ 库存不足抛 InsufficientStockException
  └─ 记录不存在抛 InventoryNotFoundException
InventoryControllerTest
  ├─ 200 查询
  ├─ 409 库存不足
  └─ 400 quantity=0
```

运行结果：两个模块测试全部通过。

## 8. Compose 中的三个服务

`compose.yaml` 增加：

```yaml
product-service:
  build:
    context: ./product-service
  ports:
    - "8081:8081"

inventory-service:
  build:
    context: ./inventory-service
  ports:
    - "8082:8082"
```

每个服务独立镜像、独立健康检查。**本机没有 Docker，未实际执行 compose up**；Maven 测试已验证服务代码。

## 9. 拆服务的代价

拆不是免费的：

- 原来一个本地事务，现在变成跨服务调用，不能靠 `@Transactional` 回滚；
- 网络会超时、丢包、重复；
- 需要处理“订单创建成功、库存预占失败”这类不一致；
- 调用链变长，排障需要 traceId；
- 部署、配置、监控的工作量都乘以服务数。

所以顺序很重要：**先模块化单体，再拆服务**。本项目的订单服务已经按 `order/`、`common/`、`security/` 分包；拆分时是把包变成进程，不是重写业务。

## 10. 改动地图

```text
pom.xml                                  # 聚合三个模块
product-service/                         # 商品服务（8081）
inventory-service/                       # 库存服务（8082）
compose.yaml                             # 增加两个服务
docs/learning/step-14.md                 # 本讲义
```

## 11. 常见坑

| 坑 | 说明 |
|---|---|
| 三个服务共用一个库 | 拆分后 schema 耦合，改表全挂 |
| 商品服务直接查订单库 | 绕过服务边界，权限和契约都失控 |
| 库存直接扣减 | 未支付订单占用库存 |
| 用 `synchronized` 保证库存 | 只在一个 JVM 内有效，多实例失效 |
| 只拆代码不拆数据 | 变成分布式单体 |
| 服务间同步调用链太长 | 一个慢服务拖垮整条下单链路 |
| 没有超时/重试/幂等 | 网络抖动导致重复扣减 |
| 接口没有版本 | 消费者升级不同步就崩 |

## 12. 动手练习（约 30 分钟）

1. 给商品服务加 `GET /api/products?ids=1,2` 批量查询，减少下单页的 N+1 调用。
2. 把库存服务的 `reserve` 改成“预占 + 释放”两个接口，并设计超时释放。
3. 画一张图：订单创建失败时，库存预占如何回滚？哪些方案可行（本地消息表、Saga、TCC）？
4. 如果商品价格在用户下单后变了，订单应该用下单时价格还是支付时价格？为什么？

## 13. 自检清单

- [ ] 能说出三个服务各自拥有什么数据。
- [ ] 能解释为什么不能共享数据库。
- [ ] 知道预占库存和扣减库存的区别。
- [ ] 知道 `ConcurrentHashMap.compute` 不能替代分布式锁。
- [ ] 能说出拆服务带来的至少三个新问题。
- [ ] 知道“先模块化单体，再拆服务”的原因。
