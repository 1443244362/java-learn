package top.zmplay.javalearn.order.dto;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import top.zmplay.javalearn.order.OrderStatus;

/**
 * 修改订单状态请求。version 由客户端从上次读取结果中带回，
 * 服务端据此做乐观锁条件更新。
 */
public record UpdateOrderStatusRequest(
        @NotNull(message = "状态不能为空")
        OrderStatus status,

        @NotNull(message = "版本号不能为空")
        @Min(value = 0, message = "版本号不能为负")
        Integer version
) {
}
