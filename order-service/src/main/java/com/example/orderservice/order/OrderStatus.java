package com.example.orderservice.order;

/** 订单状态。数据库 CHECK 约束与本枚举保持一致。 */
public enum OrderStatus {
    CREATED,
    PAID,
    CANCELLED,
    COMPLETED
}
