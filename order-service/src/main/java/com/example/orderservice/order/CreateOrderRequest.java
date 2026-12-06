package com.example.orderservice.order;

import java.math.BigDecimal;

/**
 * 创建订单的请求体。
 *
 * <p>这是 Web 层 DTO，不代表数据库实体；后续会在这一层加 Bean Validation，
 * 把“请求格式”与“订单业务规则”分开。</p>
 */
public record CreateOrderRequest(
        String productName,
        Integer quantity,
        BigDecimal totalAmount
) {
}
