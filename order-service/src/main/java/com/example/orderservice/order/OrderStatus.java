package com.example.orderservice.order;

/**
 * 订单状态机。
 *
 * <p>允许的流转是业务规则，不应该散落在 Controller 的 if 里：
 * CREATED -> PAID / CANCELLED；PAID -> COMPLETED；CANCELLED、COMPLETED 为终态。</p>
 */
public enum OrderStatus {
    CREATED,
    PAID,
    CANCELLED,
    COMPLETED;

    public boolean canTransitionTo(OrderStatus target) {
        return switch (this) {
            case CREATED -> target == PAID || target == CANCELLED;
            case PAID -> target == COMPLETED;
            case CANCELLED, COMPLETED -> false;
        };
    }
}
