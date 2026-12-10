# Step 04：参数校验

> 目标：让非法请求在进入 Service 之前就被拒绝，并返回结构一致的 400。

## 1. 为什么校验不写在 Controller 的 if 里

如果在 Controller 手写：

```java
if (request.productName() == null || request.productName().isBlank()) {
    return ResponseEntity.badRequest().body(...);
}
```

会有三个问题：

1. 每个接口都要重复写；
2. 错误格式不统一；
3. 校验规则和 DTO 分离，读代码时要来回跳。

Bean Validation 的做法是：**规则写在 DTO 字段上，Controller 只加 `@Valid`，统一异常处理器负责转 JSON**。

## 2. 改动地图

```text
order/
├── CreateOrderRequest.java   # 加 @NotBlank/@Size/@NotNull/@Min/@Max/@DecimalMin/@Digits
└── OrderController.java      # create 参数加 @Valid
common/
└── GlobalExceptionHandler.java  # 已有 MethodArgumentNotValidException → 400
```

## 3. 规则与业务规则的区别

| 类型 | 例子 | 放在哪 |
|---|---|---|
| 请求格式 | 商品名不能为空、数量至少 1 | DTO 上的 Bean Validation |
| 输入边界 | 金额最多 10 位整数、2 位小数 | DTO 上的 Bean Validation |
| 业务规则 | 商品已下架、库存不足、订单状态不允许支付 | Service / 领域对象 |

这一步只做第一、二类。不要把所有规则都塞进注解，否则业务知识会碎片化。

## 4. 关键代码

```java
public record CreateOrderRequest(
        @NotBlank(message = "商品名不能为空")
        @Size(max = 120, message = "商品名不能超过 120 个字符")
        String productName,

        @NotNull(message = "数量不能为空")
        @Min(value = 1, message = "数量至少为 1")
        @Max(value = 9999, message = "数量不能超过 9999")
        Integer quantity,

        @NotNull(message = "金额不能为空")
        @DecimalMin(value = "0.01", message = "金额必须大于 0")
        @Digits(integer = 10, fraction = 2, message = "金额最多 10 位整数、2 位小数")
        BigDecimal totalAmount
) {
}
```

Controller：

```java
public ResponseEntity<ApiResponse<OrderResponse>> create(
        @Valid @RequestBody CreateOrderRequest request) {
    ...
}
```

统一异常处理器把字段错误拼成可读消息：

```java
String message = exception.getBindingResult().getFieldErrors().stream()
        .findFirst()
        .map(error -> error.getField() + "：" + error.getDefaultMessage())
        .orElse("请求参数校验失败");
return ResponseEntity.badRequest().body(ApiResponse.failure(message));
```

## 5. 为什么用 `@NotBlank` 而不是 `@NotNull`

- `@NotNull`：只保证不是 null，`"   "` 能通过；
- `@NotBlank`：null、空串、纯空白都拒绝。

商品名这类文本字段应该用 `@NotBlank`。数量、金额是对象/数字，用 `@NotNull`。

## 6. 怎么验证

```powershell
curl.exe -i -X POST http://localhost:8080/api/orders `
  -H "Content-Type: application/json" `
  -d '{\"productName\":\"   \",\"quantity\":1,\"totalAmount\":19.90}'
```

预期：`400`，`message` 含“商品名不能为空”。

再试：

```json
{"productName":"键盘","quantity":0,"totalAmount":19.90}
```

预期：`400`，`message` 含“数量至少为 1”。

## 7. 常见坑

| 坑 | 说明 |
|---|---|
| 只加注解不加 `@Valid` | 校验不会触发 |
| 把 `@Valid` 加在类上 | 应加在方法参数上 |
| 用 `@NotNull` 校验字符串 | 纯空白会漏过去 |
| 金额用 `double` | 用 `BigDecimal`，避免精度问题 |
| 校验消息直接返回给用户 | 内部字段名可能泄露；生产可映射为错误码 |

## 8. 动手练习（约 30 分钟）

1. 给 `totalAmount` 加“最多 1000000”的上限，并补一条测试。
2. 把错误响应改成 `{success:false,message:"...",field:"quantity"}`，只返回第一个字段名。
3. 思考：如果前端传 `quantity: "2"`，Jackson 会怎么处理？这算 400 还是 500？

## 9. 自检清单

- [ ] 能说出 `@NotNull` 与 `@NotBlank` 的区别。
- [ ] 能解释为什么校验失败会进入 `GlobalExceptionHandler`。
- [ ] 知道 DTO 校验与 Service 业务校验的边界。
- [ ] 能说出 `@Digits` 的两个参数含义。
