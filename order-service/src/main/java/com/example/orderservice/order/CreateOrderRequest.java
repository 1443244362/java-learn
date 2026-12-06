package com.example.orderservice.order;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;

/**
 * 创建订单的请求体。
 *
 * <p>这里的校验是“请求格式/输入边界”，不是完整业务规则；
 * 例如库存是否足够、商品是否下架，需要在 Service 中检查。</p>
 */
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
