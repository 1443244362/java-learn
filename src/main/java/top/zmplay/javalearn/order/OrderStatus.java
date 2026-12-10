package top.zmplay.javalearn.order;

/**
 * 订单状态机。
 *
 * <pre>
 * CREATED ──► PAID ──► COMPLETED
 *    │
 *    └──────► CANCELLED
 *
 * CANCELLED、COMPLETED 为终态
 * </pre>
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
