package com.example.orderservice.outbox;

import com.example.orderservice.order.OrderCreatedEvent;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * outbox 表的一行。生产环境通常把 payload 存成 JSON + schemaVersion，
 * 这里为了教学把订单字段直接展开，查询和断言更直观。
 */
public class OrderOutboxEvent {

    private Long id;
    private String eventId;
    private Long aggregateId;
    private String eventType;
    private String productName;
    private Integer quantity;
    private BigDecimal totalAmount;
    private LocalDateTime occurredAt;
    private String status;
    private Integer retryCount;
    private LocalDateTime nextRetryAt;
    private LocalDateTime createdAt;
    private LocalDateTime sentAt;

    public static OrderOutboxEvent pending(OrderCreatedEvent event) {
        OrderOutboxEvent row = new OrderOutboxEvent();
        row.setEventId(event.eventId());
        row.setAggregateId(event.orderId());
        row.setEventType("ORDER_CREATED");
        row.setProductName(event.productName());
        row.setQuantity(event.quantity());
        row.setTotalAmount(event.totalAmount());
        row.setOccurredAt(event.occurredAt());
        row.setStatus("PENDING");
        row.setRetryCount(0);
        // 略微早于当前时间，确保第一次轮询立即拿到；否则 TIMESTAMP 的秒级精度
        // 可能让 next_retry_at 比 NOW() 大几百毫秒，事件要白等一个轮询周期。
        row.setNextRetryAt(LocalDateTime.now().minusSeconds(1));
        return row;
    }

    public OrderCreatedEvent toEvent() {
        return new OrderCreatedEvent(eventId, aggregateId, productName, quantity, totalAmount, occurredAt);
    }

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public String getEventId() {
        return eventId;
    }

    public void setEventId(String eventId) {
        this.eventId = eventId;
    }

    public Long getAggregateId() {
        return aggregateId;
    }

    public void setAggregateId(Long aggregateId) {
        this.aggregateId = aggregateId;
    }

    public String getEventType() {
        return eventType;
    }

    public void setEventType(String eventType) {
        this.eventType = eventType;
    }

    public String getProductName() {
        return productName;
    }

    public void setProductName(String productName) {
        this.productName = productName;
    }

    public Integer getQuantity() {
        return quantity;
    }

    public void setQuantity(Integer quantity) {
        this.quantity = quantity;
    }

    public BigDecimal getTotalAmount() {
        return totalAmount;
    }

    public void setTotalAmount(BigDecimal totalAmount) {
        this.totalAmount = totalAmount;
    }

    public LocalDateTime getOccurredAt() {
        return occurredAt;
    }

    public void setOccurredAt(LocalDateTime occurredAt) {
        this.occurredAt = occurredAt;
    }

    public String getStatus() {
        return status;
    }

    public void setStatus(String status) {
        this.status = status;
    }

    public Integer getRetryCount() {
        return retryCount;
    }

    public void setRetryCount(Integer retryCount) {
        this.retryCount = retryCount;
    }

    public LocalDateTime getNextRetryAt() {
        return nextRetryAt;
    }

    public void setNextRetryAt(LocalDateTime nextRetryAt) {
        this.nextRetryAt = nextRetryAt;
    }

    public LocalDateTime getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(LocalDateTime createdAt) {
        this.createdAt = createdAt;
    }

    public LocalDateTime getSentAt() {
        return sentAt;
    }

    public void setSentAt(LocalDateTime sentAt) {
        this.sentAt = sentAt;
    }
}
