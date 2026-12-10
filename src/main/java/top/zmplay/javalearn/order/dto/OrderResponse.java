package top.zmplay.javalearn.order.dto;

import top.zmplay.javalearn.order.OrderStatus;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 对外的只读 DTO。不暴露 updatedAt 等内部字段。
 * version 用于乐观锁，客户端修改状态时需原样带回。
 */
public record OrderResponse(
        Long id,
        String productName,
        Integer quantity,
        BigDecimal totalAmount,
        OrderStatus status,
        LocalDateTime createdAt,
        Integer version
) {
}
