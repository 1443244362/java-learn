# Step 11：OpenAPI 与 Swagger UI

> 目标：接口文档由代码生成，和实现同步；前端/测试可以直接在 Swagger UI 里发请求，不再靠 Word 文档和口头约定。

## 1. 为什么需要 OpenAPI

没有接口契约时：

- 前端不知道字段名、类型、是否必填；
- 测试不知道 400/404/409 的响应体；
- 新同事只能读 Controller 猜；
- 文档写完就过期。

OpenAPI 是一份机器可读的 JSON/YAML 契约，Swagger UI 是它的可视化界面。Springdoc 从 Controller、注解、Bean Validation 自动生成这份契约。

## 2. 依赖

```xml
<dependency>
  <groupId>org.springdoc</groupId>
  <artifactId>springdoc-openapi-starter-webmvc-ui</artifactId>
  <version>3.2.1</version>
</dependency>
```

Boot 4 / Spring 7 需要 springdoc 3.x；2.x 是给 Boot 3 的，不要混用。

启动后：

| 地址 | 内容 |
|---|---|
| `/v3/api-docs` | OpenAPI JSON |
| `/swagger-ui.html` | Swagger UI（302 到 `/swagger-ui/index.html`） |

## 3. 元信息

```java
@Configuration
public class OpenApiConfig {
    @Bean
    public OpenAPI orderServiceOpenApi() {
        return new OpenAPI().info(new Info()
                .title("Order Service API")
                .version("v1")
                .description("Java 学习项目：订单创建、查询、状态流转、分页与幂等。"));
    }
}
```

`Info` 是文档的门面：标题、版本、描述、联系人。版本号要和 API 兼容性策略一致，不能永远写 `v1`。

## 4. 给接口加语义

```java
@Tag(name = "订单", description = "订单创建、查询、状态流转与分页")
@RestController
@RequestMapping("/api/orders")
public class OrderController {

    @Operation(summary = "分页查询订单", description = "page 从 1 开始，size 最大 100；status 可选")
    @GetMapping
    public ApiResponse<PageResponse<OrderResponse>> list(...) { ... }
}
```

- `@Tag` 给一组接口分类；
- `@Operation` 给单个接口写摘要和详细说明；
- 参数上的 `@Min/@Max/@NotNull` 会被 springdoc 读成 schema 约束；
- 返回的 record 会自动生成 schema。

不要给每个字段都堆注解，优先让类型和校验表达约束；只有“业务含义”是类型表达不了的，才写 `@Schema(description=...)`。

## 5. 文档里应该出现什么

一个好的接口文档至少包含：

- 路径、方法、参数位置（path/query/header/body）；
- 请求字段类型、是否必填、取值范围；
- 成功响应示例；
- 错误响应：400/404/409 的 `code` 和触发条件；
- 幂等键、版本号这类“调用方必须理解”的协议。

Swagger 自动生成的是“结构”，错误语义仍要靠 `@Operation` 描述和讲义补齐。

## 6. 生产环境怎么处理

Swagger UI 是开发工具，不是给公网用户看的：

```yaml
springdoc:
  api-docs:
    enabled: false
  swagger-ui:
    enabled: false
```

或者只在 `dev` profile 开启：

```yaml
springdoc:
  api-docs:
    enabled: true
```

生产关闭可以：

- 减少攻击面（接口枚举）；
- 避免暴露内部字段；
- 减少不必要的 Bean 初始化。

## 7. 本步实际结果

`/v3/api-docs` 返回：

```json
{
  "info": {"title": "Order Service API", "version": "v1"},
  "paths": {
    "/api/orders": {},
    "/api/orders/{id}": {},
    "/api/orders/{id}/status": {}
  }
}
```

Swagger UI：`/swagger-ui.html` 302 → `/swagger-ui/index.html`，最终 200。

## 8. 改动地图

```text
pom.xml                                      # springdoc 依赖
common/OpenApiConfig.java                    # OpenAPI 元信息
order/OrderController.java                   # @Tag / @Operation
resources/application.yaml                   # api-docs / swagger-ui 路径
```

## 9. 常见坑

| 坑 | 说明 |
|---|---|
| Boot 4 用 springdoc 2.x | 启动失败或文档空白 |
| 只写 `@Operation` 不写参数约束 | 文档里没有最小值/必填 |
| 生产暴露 Swagger | 接口被枚举，增加攻击面 |
| 文档版本永远 v1 | 破坏性变更无法区分 |
| 把内部 DTO 直接暴露 | 字段耦合，重构就破坏契约 |
| 忽略错误响应 | 前端只能靠猜处理 409 |
| 文档和实现两套 | 迟早不一致，应以代码为准 |

## 10. 动手练习（约 30 分钟）

1. 给 404/409 响应加 `@ApiResponse` 注解，写清 `code`。
2. 把 `OrderResponse` 的 `status` 改成枚举 schema，观察文档变化。
3. 用 `springdoc.api-docs.enabled=false` 启动，确认 Swagger 404。

## 11. 自检清单

- [ ] 知道 OpenAPI 与 Swagger UI 的关系。
- [ ] 能说出 springdoc 3.x 与 Boot 4 的版本对应。
- [ ] 知道生产为什么要关闭文档。
- [ ] 能区分“结构契约”和“错误语义”。
