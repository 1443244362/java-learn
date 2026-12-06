package com.example.orderservice.order;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.UUID;

/**
 * 订单创建事件。
 *
 * <p>eventId 是消费端幂等的关键：MQ 至少一次投递，同一个 eventId 可能被消费多次。</p>
 */
public record OrderCreatedEvent(
        String eventId,
        Long orderId,
        String productName,
        Integer quantity,
        BigDecimal totalAmount,
        LocalDateTime occurredAt) {

    public static OrderCreatedEvent of(Order order) {
        return new OrderCreatedEvent(
                UUID.randomUUID().toString(),
                order.getId(),
                order.getProductName(),
                order.getQuantity(),
                order.getTotalAmount(),
                LocalDateTime.now());
    }
}
