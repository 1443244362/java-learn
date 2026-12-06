package com.example.orderservice.order;

import java.math.BigDecimal;

/**
 * 订单接口返回给调用方的数据。
 *
 * <p>包含 version，客户端修改状态时要原样带回，用于乐观锁。</p>
 */
public record OrderResponse(
        Long id,
        String productName,
        Integer quantity,
        BigDecimal totalAmount,
        String status,
        Integer version
) {
}
