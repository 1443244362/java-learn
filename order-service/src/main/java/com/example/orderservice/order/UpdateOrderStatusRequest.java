package com.example.orderservice.order;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

/**
 * 修改订单状态的请求。
 *
 * <p>必须携带客户端读到的 version，服务端用 {@code WHERE version = ?} 做乐观锁；
 * version 不匹配说明数据已被别人改过，返回 409。</p>
 */
public record UpdateOrderStatusRequest(
        @NotNull(message = "目标状态不能为空")
        OrderStatus status,

        @NotNull(message = "版本号不能为空")
        @Min(value = 0, message = "版本号不能为负数")
        Integer version
) {
}
