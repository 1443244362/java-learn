package com.example.orderservice.order;

import java.math.BigDecimal;

/** 订单接口返回给调用方的数据。 */
public record OrderResponse(
        Long id,
        String productName,
        Integer quantity,
        BigDecimal totalAmount,
        String status
) {
}
